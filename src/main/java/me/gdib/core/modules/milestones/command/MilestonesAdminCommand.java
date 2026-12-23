package me.gdib.core.modules.milestones.command;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.milestones.model.MilestoneRecord;
import me.gdib.core.modules.milestones.model.MilestoneScope;
import me.gdib.core.modules.milestones.service.MilestonesService;
import me.gdib.core.modules.milestones.storage.MilestoneDeliveryJournal;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.modules.statistics.service.StatsService;

/** Administrative inspection and cascading reset of milestone progress. */
public final class MilestonesAdminCommand implements CoreCommand {
    private static final String PERMISSION = "gdib.command.milestonesadmin";
    private static final Map<String, String> CATEGORIES = new HashMap<>();
    static {
        CATEGORIES.put("player-kills", "player:kills");
        CATEGORIES.put("player-levels", "player:levels");
        CATEGORIES.put("player-killstreak", "player:killstreak");
        CATEGORIES.put("player-playtime", "player:playtime");
        CATEGORIES.put("clan-kills", "clan:kills");
        CATEGORIES.put("clan-levels", "clan:levels");
        CATEGORIES.put("clan-killstreak", "clan:killstreak");
        CATEGORIES.put("clan-koth-captures", "clan:koth-captures");
    }

    private final MilestonesService milestones;
    private final StatsService statistics;
    private final ClanService clans;
    private final MessageManager messages;
    private final MilestoneDeliveryJournal journal;
    private final CoreConfig coreConfig;
    private final Map<String, PendingConfirmation> confirmations = new HashMap<>();

    public MilestonesAdminCommand(MilestonesService milestones, StatsService statistics,
            ClanService clans, MessageManager messages, MilestoneDeliveryJournal journal, CoreConfig coreConfig) {
        this.milestones = milestones;
        this.statistics = statistics;
        this.clans = clans;
        this.messages = messages;
        this.journal = journal;
        this.coreConfig = coreConfig;
    }

    @Override public String getName() { return "milestones"; }
    @Override public String getDescription() { return "Administrate player and clan milestones."; }
    @Override public String getUsage() { return "/milestones <help|check|reset>"; }
    @Override public String getUsage(CommandContext context) {
        if (context == null || context.getArgumentCount() == 0) return getUsage();
        String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
        if ("check".equals(sub)) return "/milestones check <player> <category> <milestone>";
        if ("reset".equals(sub)) return "/milestones reset <player|clan> <category> [milestone|all]";
        return getUsage();
    }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (!sender.hasPermission(PERMISSION)) return CommandResult.NO_PERMISSION;
        if (!milestones.isReady() || !statistics.isReady() || !clans.isReady()) {
            sender.sendMessage(messages.get("milestones.errors.loading"));
            return CommandResult.SUCCESS;
        }
        if (context.getArgumentCount() == 0 || "help".equalsIgnoreCase(context.getArgument(0))) {
            for (String line : messages.getList("milestones.admin.help")) sender.sendMessage(line);
            return CommandResult.SUCCESS;
        }
        String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
        if ("check".equals(sub)) return check(context);
        if ("reset".equals(sub)) return reset(context);
        return CommandResult.USAGE_ERROR;
    }

    private CommandResult check(CommandContext context) {
        if (context.getArgumentCount() != 4) return CommandResult.USAGE_ERROR;
        Target target = resolve(context.getArgument(1));
        if (target == null) {
            send(context.getSender(), "milestones.admin.errors.invalid-target", "player", context.getArgument(1));
            return CommandResult.SUCCESS;
        }
        Category category = parseCategory(context.getArgument(2));
        if (category == null) {
            send(context.getSender(), "milestones.errors.invalid-category", "category", context.getArgument(2));
            return CommandResult.SUCCESS;
        }
        Integer milestoneId = parseId(context.getArgument(3));
        if (milestoneId == null || !milestones.getRequirements(category.key).containsKey(milestoneId)) {
            send(context.getSender(), "milestones.admin.check.not-found", "milestone", context.getArgument(3));
            return CommandResult.SUCCESS;
        }
        if (category.scope == MilestoneScope.CLAN && target.clanId == null) {
            send(context.getSender(), "milestones.admin.errors.target-no-clan", "player", target.name);
            return CommandResult.SUCCESS;
        }
        MilestoneRecord record = milestones.getRecord(category.scope, target.ownerId(category.scope), category.name);
        long progress = record == null ? 0L : record.getProgress();
        long requirement = milestones.getRequirements(category.key).get(milestoneId);
        String state = "locked";
        if (record != null && record.isUnlocked(milestoneId)) {
            if (category.scope == MilestoneScope.PLAYER) state = record.isClaimed(milestoneId) ? "claimed" : "unlocked";
            else if (record.hasMemberClaimed(milestoneId, target.playerId)) state = "claimed";
            else if (record.isEligible(milestoneId, target.playerId)) state = "eligible";
            else if (record.getRevoked(milestoneId).contains(target.playerId)) state = "revoked";
            else state = "not-eligible";
        }
        send(context.getSender(), "milestones.admin.check.header", "player", target.name);
        send(context.getSender(), "milestones.admin.check.entry", "milestone", milestoneId,
                "progress", progress, "requirement", requirement, "state", state);
        return CommandResult.SUCCESS;
    }

    private CommandResult reset(CommandContext context) {
        if (context.getArgumentCount() < 3 || context.getArgumentCount() > 4) return CommandResult.USAGE_ERROR;
        CommandSender sender = context.getSender();
        String selector = context.getArgument(2).toLowerCase(Locale.ROOT);
        Target target = null;
        // A full clan reset may be addressed directly by clan name; other reset
        // selectors continue to require a player target.
        if ("clan".equals(selector)) {
            Clan namedClan = clans.getClanByName(context.getArgument(1)).orElse(null);
            if (namedClan != null) target = Target.forClan(namedClan);
        }
        if (target == null) target = resolve(context.getArgument(1));
        if (target == null) {
            send(sender, "milestones.admin.errors.invalid-target", "player", context.getArgument(1));
            return CommandResult.SUCCESS;
        }
        boolean full = context.getArgumentCount() == 3 || "all".equalsIgnoreCase(context.getArgument(3));
        java.util.List<ResetTask> tasks = new java.util.ArrayList<>();
        if ("player".equals(selector) || "all".equals(selector)) {
            for (String category : new String[] {"kills", "levels", "killstreak", "playtime"})
                tasks.add(new ResetTask(MilestoneScope.PLAYER, target.playerId, category, null));
        }
        if ("clan".equals(selector) || "all".equals(selector)) {
            if (target.clanId == null) { send(sender, "milestones.admin.errors.target-no-clan", "player", target.name); return CommandResult.SUCCESS; }
            for (String category : new String[] {"kills", "levels", "killstreak", "koth-captures"})
                tasks.add(new ResetTask(MilestoneScope.CLAN, target.clanId, category, null));
        }
        if (tasks.isEmpty()) {
            Category category = parseCategory(selector);
            if (category == null) { send(sender, "milestones.errors.invalid-category", "category", selector); return CommandResult.SUCCESS; }
            if (category.scope == MilestoneScope.CLAN && target.clanId == null) { send(sender, "milestones.admin.errors.target-no-clan", "player", target.name); return CommandResult.SUCCESS; }
            Integer milestoneId = null;
            if (!full) {
                milestoneId = parseId(context.getArgument(3));
                if (milestoneId == null || !milestones.getRequirements(category.key).containsKey(milestoneId)) {
                    send(sender, "milestones.admin.check.not-found", "milestone", context.getArgument(3));
                    return CommandResult.SUCCESS;
                }
            }
            tasks.add(new ResetTask(category.scope, target.ownerId(category.scope), category.name, milestoneId));
        } else if (!full) return CommandResult.USAGE_ERROR;

        // Capture the resolved target for asynchronous callbacks; the local variable above
        // is assigned during resolution and therefore is not effectively final.
        final Target resetTarget = target;
        StringBuilder fingerprint = new StringBuilder("reset:").append(resetTarget.playerId);
        for (ResetTask task : tasks) fingerprint.append('|').append(task.scope).append(':').append(task.owner).append(':').append(task.category).append(':').append(task.fromMilestone);
        String canonical = "/milestones reset " + resetTarget.name + " " + selector + (context.getArgumentCount() == 4 ? " " + context.getArgument(3) : "");
        if (!confirm(sender, fingerprint.toString(), canonical)) return CommandResult.SUCCESS;

        // Inspect the durable journal before touching milestone records. Uncertain deliveries
        // are deliberately retained and block the reset to prevent duplicate rewards.
        journal.loadUnfinished().thenCompose(unfinished -> onMainThread(() -> {
            for (ResetTask task : tasks) for (MilestoneDeliveryJournal.Entry entry : unfinished) {
                if (entry.getScope() == task.scope && task.owner.equals(entry.getOwnerId())
                        && task.category.equals(entry.getCategory())
                        && (task.fromMilestone == null || entry.getMilestoneId() >= task.fromMilestone))
                    throw new IllegalStateException("An unfinished reward delivery is present.");
            }
            java.util.List<CompletableFuture<Void>> deletes = new java.util.ArrayList<>();
            for (ResetTask task : tasks) {
                MilestoneRecord record = milestones.getRecord(task.scope, task.owner, task.category);
                if (record == null) continue;
                for (Integer id : milestones.getRequirements(task.scope.name().toLowerCase(Locale.ROOT) + "-" + task.category).keySet()) {
                    if (task.fromMilestone != null && id < task.fromMilestone) continue;
                    if (task.scope == MilestoneScope.PLAYER) {
                        deletes.add(journal.deleteCompleted(task.scope, task.owner, task.category, id, resetTarget.playerId));
                    } else {
                        java.util.Set<UUID> claimants = new java.util.HashSet<>(record.getEligible(id));
                        claimants.addAll(record.getMemberClaims(id));
                        for (UUID claimant : claimants) deletes.add(journal.deleteCompleted(task.scope, task.owner, task.category, id, claimant));
                    }
                }
            }
            return CompletableFuture.allOf(deletes.toArray(new CompletableFuture<?>[0]));
        })).thenCompose(ignored -> onMainThread(() -> {
            java.util.List<CompletableFuture<Void>> resets = new java.util.ArrayList<>();
            for (ResetTask task : tasks) resets.add(task.fromMilestone == null
                    ? milestones.resetCategory(task.scope, task.owner, task.category)
                    : milestones.resetClaimsFrom(task.scope, task.owner, task.category, task.fromMilestone));
            return CompletableFuture.allOf(resets.toArray(new CompletableFuture<?>[0]));
        }).thenCompose(future -> future)).whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(
                Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
                    if (sender instanceof Player && !((Player) sender).isOnline()) return;
                    if (error != null) {
                        Throwable cause = error;
                        while (cause.getCause() != null) cause = cause.getCause();
                        org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("gdibCore");
                        if (plugin != null) plugin.getLogger().log(java.util.logging.Level.SEVERE,
                                "Milestones reset failed for " + resetTarget.name + " (" + selector + ").", cause);
                        send(sender, "milestones.admin.errors.reset-failed");
                    }
                    else send(sender, "milestones.admin.reset.success", "player", resetTarget.name, "category", selector,
                            "milestone", context.getArgumentCount() == 4 ? context.getArgument(3) : "all");
                }));
        return CommandResult.SUCCESS;
    }

    private boolean confirm(CommandSender sender, String fingerprint, String action) {
        if (!(sender instanceof Player)) return true;
        String key = ((Player) sender).getUniqueId().toString();
        long now = System.nanoTime();
        PendingConfirmation pending = confirmations.get(key);
        if (pending != null && pending.fingerprint.equals(fingerprint) && now <= pending.expiresAt) {
            confirmations.remove(key); return true;
        }
        if (pending != null && now > pending.expiresAt) {
            confirmations.remove(key); sender.sendMessage(messages.get("general.confirmation-expired"));
        }
        long timeout = coreConfig.getConfirmationTimeoutSeconds();
        confirmations.put(key, new PendingConfirmation(fingerprint, now + TimeUnit.SECONDS.toNanos(timeout)));
        Map<String, String> values = new HashMap<>(); values.put("seconds", String.valueOf(timeout)); values.put("action", action);
        sender.sendMessage(messages.get("general.confirmation-required", values));
        return false;
    }



    private Target resolve(String name) {
        PlayerStats stats = statistics.findByName(name);
        Player online = Bukkit.getPlayerExact(name);
        if (stats == null && online == null) return null;
        UUID id = stats != null ? stats.getUniqueId() : online.getUniqueId();
        String display = stats != null ? stats.getName() : online.getName();
        Clan clan = clans.getClanByMember(id).orElse(null);
        return new Target(id, display, clan == null ? null : clan.getUniqueId());
    }

    private Category parseCategory(String input) {
        String normalized = input.toLowerCase(Locale.ROOT).replace('_', '-');
        String value = CATEGORIES.get(normalized);
        if (value == null) return null;
        String[] parts = value.split(":", 2);
        MilestoneScope scope = "player".equals(parts[0]) ? MilestoneScope.PLAYER : MilestoneScope.CLAN;
        return new Category(scope, parts[1], normalized);
    }

    private Integer parseId(String value) {
        try { int id = Integer.parseInt(value); return id > 0 ? id : null; }
        catch (NumberFormatException ex) { return null; }
    }

    private <T> CompletableFuture<T> onMainThread(java.util.concurrent.Callable<T> action) {
        CompletableFuture<T> future = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
            try { future.complete(action.call()); }
            catch (Throwable error) { future.completeExceptionally(error); }
        });
        return future;
    }

    private void send(CommandSender sender, String path, Object... pairs) {
        Map<String, String> placeholders = new HashMap<>();

        for (int i = 0; i + 1 < pairs.length; i += 2) {
            placeholders.put(
                    String.valueOf(pairs[i]),
                    String.valueOf(pairs[i + 1])
            );
        }

        sender.sendMessage(messages.get(path, placeholders));
    }

    private static final class ResetTask {
        final MilestoneScope scope; final UUID owner; final String category; final Integer fromMilestone;
        ResetTask(MilestoneScope scope, UUID owner, String category, Integer fromMilestone) {
            this.scope = scope; this.owner = owner; this.category = category; this.fromMilestone = fromMilestone;
        }
    }
    private static final class PendingConfirmation {
        final String fingerprint; final long expiresAt;
        PendingConfirmation(String fingerprint, long expiresAt) { this.fingerprint = fingerprint; this.expiresAt = expiresAt; }
    }
    private static final class Target {
        final UUID playerId;
        final String name;
        final UUID clanId;
        Target(UUID playerId, String name, UUID clanId) {
            this.playerId = playerId; this.name = name; this.clanId = clanId;
        }
        static Target forClan(Clan clan) {
            return new Target(null, clan.getName(), clan.getUniqueId());
        }
        UUID ownerId(MilestoneScope scope) {
            if (scope == MilestoneScope.PLAYER) return playerId;
            if (clanId == null) throw new IllegalStateException("Target player is not in a clan");
            return clanId;
        }
    }
    private static final class Category {
        final MilestoneScope scope;
        final String name, key;
        Category(MilestoneScope scope, String name, String key) {
            this.scope = scope; this.name = name; this.key = key;
        }
    }
}
