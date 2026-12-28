package me.gdib.core.modules.milestones.command;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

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
	private static final String[] PLAYER_CATEGORIES = { "kills", "levels", "killstreak", "playtime" };
	private static final String[] CLAN_CATEGORIES = { "kills", "levels", "killstreak", "koth-captures" };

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

	public MilestonesAdminCommand(MilestonesService milestones, StatsService statistics, ClanService clans,
			MessageManager messages, MilestoneDeliveryJournal journal, CoreConfig coreConfig) {
		this.milestones = milestones;
		this.statistics = statistics;
		this.clans = clans;
		this.messages = messages;
		this.journal = journal;
		this.coreConfig = coreConfig;
	}

	@Override
	public String getName() {
		return "milestones";
	}

	@Override
	public String getDescription() {
		return "Administrate player and clan milestones.";
	}

	@Override
	public String getUsage() {
		return "/milestones <help|check|reset>";
	}

	@Override
	public String getUsage(CommandContext context) {
		if (context == null || context.getArgumentCount() == 0)
			return getUsage();
		String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
		if ("check".equals(sub))
			return "/milestones check <player|clan> <category> <milestone>";
		if ("reset".equals(sub))
			return "/milestones reset <player|clan> <category> [milestone] | /milestones reset <player> <player|clan|all>";
		return getUsage();
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission(PERMISSION))
			return CommandResult.NO_PERMISSION;
		if (!milestones.isReady() || !statistics.isReady() || !clans.isReady()) {
			sender.sendMessage(messages.get("milestones.errors.loading"));
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() == 0 || "help".equalsIgnoreCase(context.getArgument(0))) {
			for (String line : messages.getList("milestones.admin.help"))
				sender.sendMessage(line);
			return CommandResult.SUCCESS;
		}
		String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
		if ("check".equals(sub))
			return check(context);
		if ("reset".equals(sub))
			return reset(context);
		for (String line : messages.getList("milestones.admin.help"))
			sender.sendMessage(line);
		return CommandResult.SUCCESS;
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		if (!context.getSender().hasPermission(PERMISSION)) return java.util.Collections.emptyList();
		int count = context.getArgumentCount();
		String sub = count > 0 ? context.getArgument(0).toLowerCase(Locale.ROOT) : "";
		if (count == 1) return java.util.Arrays.asList("help", "check", "reset");
		if ("check".equals(sub)) {
			if (count == 2) return targetNames(true);
			if (count == 3) return categoryNames();
			if (count == 4) return milestoneIds(context.getArgument(2));
		}
		if ("reset".equals(sub)) {
			if (count == 2) return targetNames(true);
			if (count == 3) {
				List<String> values = new ArrayList<>(categoryNames());
				values.addAll(java.util.Arrays.asList("player", "clan", "all"));
				return values;
			}
			if (count == 4) {
				Category category = parseCategory(context.getArgument(2));
				List<String> values = new ArrayList<>();
				if (category != null) values.addAll(milestoneIds(context.getArgument(2)));
				values.add("all");
				return values;
			}
		}
		return java.util.Collections.emptyList();
	}

	private List<String> categoryNames() {
		return java.util.Arrays.asList("player-kills", "player-levels", "player-killstreak", "player-playtime",
				"clan-kills", "clan-levels", "clan-killstreak", "clan-koth-captures");
	}

	private List<String> milestoneIds(String categoryName) {
		Category category = parseCategory(categoryName);
		if (category == null) return java.util.Collections.emptyList();
		List<String> ids = new ArrayList<>();
		for (Integer id : milestones.getRequirements(category.key).keySet()) ids.add(String.valueOf(id));
		return ids;
	}

	private List<String> targetNames(boolean includeClanNames) {
		java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
		for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
		for (PlayerStats record : statistics.getAll()) names.add(record.getName());
		if (includeClanNames) for (Clan clan : clans.getAllClans()) names.add(clan.getName());
		return new ArrayList<>(names);
	}

	private CommandResult check(CommandContext context) {
		if (context.getArgumentCount() != 4)
			return CommandResult.USAGE_ERROR;
		CommandSender sender = context.getSender();
		Category category = parseCategory(context.getArgument(2));
		if (category == null) {
			send(sender, "milestones.errors.invalid-category", "category", context.getArgument(2));
			return CommandResult.SUCCESS;
		}

		Target target = resolveCategoryTarget(context.getArgument(1), category);
		if (target == null) {
			send(sender, "milestones.admin.errors.invalid-target", "target", context.getArgument(1));
			return CommandResult.SUCCESS;
		}

		Integer milestoneId = parseId(context.getArgument(3));
		if (milestoneId == null || !milestones.getRequirements(category.key).containsKey(milestoneId)) {
			send(sender, "milestones.admin.check.not-found", "milestone", context.getArgument(3));
			return CommandResult.SUCCESS;
		}

		MilestoneRecord record = milestones.getRecord(category.scope, target.ownerId(category.scope), category.name);
		long progress = record == null ? 0L : record.getProgress();
		long requirement = milestones.getRequirements(category.key).get(milestoneId);
		String state = "locked";
		if (record != null && record.isUnlocked(milestoneId)) {
			if (category.scope == MilestoneScope.PLAYER) {
				state = record.isClaimed(milestoneId) ? "claimed" : "unlocked";
			} else if (target.playerId == null) {
				// A direct clan lookup has no individual claimant context. Report the
				// shared clan milestone state, not an arbitrary member's claim state.
				state = "unlocked";
			} else if (record.hasMemberClaimed(milestoneId, target.playerId)) {
				state = "claimed";
			} else if (record.isEligible(milestoneId, target.playerId)) {
				state = "eligible";
			} else if (record.getRevoked(milestoneId).contains(target.playerId)) {
				state = "revoked";
			} else {
				state = "not-eligible";
			}
		}
		send(sender, "milestones.admin.check.header", "target", target.name);
		send(sender, "milestones.admin.check.entry", "milestone", milestoneId, "progress", progress,
				"requirement", requirement, "state", state);
		return CommandResult.SUCCESS;
	}

	private CommandResult reset(CommandContext context) {
		if (context.getArgumentCount() < 3 || context.getArgumentCount() > 4)
			return CommandResult.USAGE_ERROR;

		CommandSender sender = context.getSender();
		String selector = context.getArgument(2).toLowerCase(Locale.ROOT);
		List<ResetTask> tasks = new ArrayList<>();
		Target target;
		String categoryLabel = selector;
		String milestoneLabel = "all";

		// Group resets deliberately use a player as the lookup target. The clan
		// group is resolved from that player's current clan membership.
		if ("player".equals(selector) || "clan".equals(selector) || "all".equals(selector)) {
			if (context.getArgumentCount() != 3)
				return CommandResult.USAGE_ERROR;
			target = resolvePlayer(context.getArgument(1));
			if (target == null) {
				send(sender, "milestones.admin.errors.invalid-target", "target", context.getArgument(1));
				return CommandResult.SUCCESS;
			}
			if ("player".equals(selector) || "all".equals(selector)) {
				for (String category : PLAYER_CATEGORIES)
					tasks.add(new ResetTask(MilestoneScope.PLAYER, target.playerId, category, null));
			}
			if ("clan".equals(selector) || "all".equals(selector)) {
				if (target.clanId == null) {
					send(sender, "milestones.admin.errors.target-no-clan", "player", target.name);
					return CommandResult.SUCCESS;
				}
				for (String category : CLAN_CATEGORIES)
					tasks.add(new ResetTask(MilestoneScope.CLAN, target.clanId, category, null));
			}
		} else {
			// Category resets resolve their target according to the category prefix:
			// player-* takes a player name; clan-* takes a clan name directly.
			Category category = parseCategory(selector);
			if (category == null) {
				send(sender, "milestones.errors.invalid-category", "category", selector);
				return CommandResult.SUCCESS;
			}
			target = resolveCategoryTarget(context.getArgument(1), category);
			if (target == null) {
				send(sender, "milestones.admin.errors.invalid-target", "target", context.getArgument(1));
				return CommandResult.SUCCESS;
			}

			Integer fromMilestone = null;
			if (context.getArgumentCount() == 4 && !"all".equalsIgnoreCase(context.getArgument(3))) {
				fromMilestone = parseId(context.getArgument(3));
				if (fromMilestone == null || !milestones.getRequirements(category.key).containsKey(fromMilestone)) {
					send(sender, "milestones.admin.check.not-found", "milestone", context.getArgument(3));
					return CommandResult.SUCCESS;
				}
			}
			tasks.add(new ResetTask(category.scope, target.ownerId(category.scope), category.name, fromMilestone));
			milestoneLabel = fromMilestone == null ? "all" : String.valueOf(fromMilestone);
		}

		final Target resetTarget = target;
		StringBuilder fingerprint = new StringBuilder("reset:").append(resetTarget.playerId == null
				? resetTarget.clanId : resetTarget.playerId);
		for (ResetTask task : tasks)
			fingerprint.append('|').append(task.scope).append(':').append(task.owner).append(':').append(task.category)
					.append(':').append(task.fromMilestone);

		String canonical = "/milestones reset " + resetTarget.name + " " + selector
				+ (context.getArgumentCount() == 4 ? " " + context.getArgument(3) : "");
		if (!confirm(sender, fingerprint.toString(), canonical))
			return CommandResult.SUCCESS;

		final String resultCategory = categoryLabel;
		final String resultMilestone = milestoneLabel;
		journal.loadUnfinished().thenCompose(unfinished -> onMainThread(() -> {
			for (ResetTask task : tasks) {
				for (MilestoneDeliveryJournal.Entry entry : unfinished) {
					if (entry.getScope() == task.scope && task.owner.equals(entry.getOwnerId())
							&& task.category.equals(entry.getCategory())
							&& (task.fromMilestone == null || entry.getMilestoneId() >= task.fromMilestone))
						throw new IllegalStateException("An unfinished reward delivery is present.");
				}
			}

			List<CompletableFuture<Void>> deletes = new ArrayList<>();
			for (ResetTask task : tasks) {
				MilestoneRecord record = milestones.getRecord(task.scope, task.owner, task.category);
				if (record == null)
					continue;
				String requirementKey = task.scope.name().toLowerCase(Locale.ROOT) + "-" + task.category;
				for (Integer id : milestones.getRequirements(requirementKey).keySet()) {
					if (task.fromMilestone != null && id < task.fromMilestone)
						continue;
					if (task.scope == MilestoneScope.PLAYER) {
						deletes.add(journal.deleteCompleted(task.scope, task.owner, task.category, id,
								resetTarget.playerId));
					} else {
						Set<UUID> claimants = new HashSet<>(record.getEligible(id));
						claimants.addAll(record.getMemberClaims(id));
						for (UUID claimant : claimants)
							deletes.add(journal.deleteCompleted(task.scope, task.owner, task.category, id, claimant));
					}
				}
			}
			return CompletableFuture.allOf(deletes.toArray(new CompletableFuture<?>[0]));
		})).thenCompose(ignored -> onMainThread(() -> {
			List<CompletableFuture<Void>> resets = new ArrayList<>();
			for (ResetTask task : tasks) {
				if (task.fromMilestone != null) {
					resets.add(milestones.resetClaimsFrom(task.scope, task.owner, task.category, task.fromMilestone));
				} else if (task.scope == MilestoneScope.CLAN) {
					Set<UUID> members = clans.getClan(task.owner)
							.map(clan -> new LinkedHashSet<>(clan.getMembers().keySet()))
							.orElseGet(LinkedHashSet::new);
					resets.add(milestones.resetCategory(task.scope, task.owner, task.category, members));
				} else {
					resets.add(milestones.resetCategory(task.scope, task.owner, task.category));
				}
			}
			return CompletableFuture.allOf(resets.toArray(new CompletableFuture<?>[0]));
		}).thenCompose(future -> future)).whenComplete((ignored, error) -> Bukkit.getScheduler()
				.runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
					if (sender instanceof Player && !((Player) sender).isOnline())
						return;
					if (error != null) {
						Throwable cause = error;
						while (cause.getCause() != null)
							cause = cause.getCause();
						org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("gdibCore");
						if (plugin != null)
							plugin.getLogger().log(java.util.logging.Level.SEVERE,
									"Milestones reset failed for " + resetTarget.name + " (" + resultCategory + ").", cause);
						send(sender, "milestones.admin.errors.reset-failed");
					} else {
						send(sender, "milestones.admin.reset.success", "target", resetTarget.name,
								"category", resultCategory, "milestone", resultMilestone);
					}
				}));
		return CommandResult.SUCCESS;
	}

	private boolean confirm(CommandSender sender, String fingerprint, String action) {
		if (!(sender instanceof Player))
			return true;
		String key = ((Player) sender).getUniqueId().toString();
		long now = System.nanoTime();
		PendingConfirmation pending = confirmations.get(key);
		if (pending != null && pending.fingerprint.equals(fingerprint) && now <= pending.expiresAt) {
			confirmations.remove(key);
			return true;
		}
		if (pending != null && now > pending.expiresAt) {
			confirmations.remove(key);
			sender.sendMessage(messages.get("general.confirmation-expired"));
		}
		long timeout = coreConfig.getConfirmationTimeoutSeconds();
		confirmations.put(key, new PendingConfirmation(fingerprint, now + TimeUnit.SECONDS.toNanos(timeout)));
		Map<String, String> values = new HashMap<>();
		values.put("seconds", String.valueOf(timeout));
		values.put("action", action);
		sender.sendMessage(messages.get("general.confirmation-required", values));
		return false;
	}

	private Target resolveCategoryTarget(String name, Category category) {
		return category.scope == MilestoneScope.PLAYER ? resolvePlayer(name) : resolveClan(name);
	}

	private Target resolvePlayer(String name) {
		PlayerStats stats = statistics.findByName(name);
		Player online = Bukkit.getPlayerExact(name);
		if (stats == null && online == null)
			return null;
		UUID id = stats != null ? stats.getUniqueId() : online.getUniqueId();
		String display = stats != null ? stats.getName() : online.getName();
		Clan clan = clans.getClanByMember(id).orElse(null);
		return Target.forPlayer(id, display, clan == null ? null : clan.getUniqueId());
	}

	private Target resolveClan(String name) {
		Clan clan = clans.getClanByName(name).orElse(null);
		return clan == null ? null : Target.forClan(clan);
	}

	private Category parseCategory(String input) {
		String normalized = input.toLowerCase(Locale.ROOT).replace('_', '-');
		String value = CATEGORIES.get(normalized);
		if (value == null)
			return null;
		String[] parts = value.split(":", 2);
		MilestoneScope scope = "player".equals(parts[0]) ? MilestoneScope.PLAYER : MilestoneScope.CLAN;
		return new Category(scope, parts[1], normalized);
	}

	private Integer parseId(String value) {
		try {
			int id = Integer.parseInt(value);
			return id > 0 ? id : null;
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private <T> CompletableFuture<T> onMainThread(java.util.concurrent.Callable<T> action) {
		CompletableFuture<T> future = new CompletableFuture<>();
		Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
			try {
				future.complete(action.call());
			} catch (Throwable error) {
				future.completeExceptionally(error);
			}
		});
		return future;
	}

	private void send(CommandSender sender, String path, Object... pairs) {
		Map<String, String> placeholders = new HashMap<>();
		for (int i = 0; i + 1 < pairs.length; i += 2)
			placeholders.put(String.valueOf(pairs[i]), String.valueOf(pairs[i + 1]));
		sender.sendMessage(messages.get(path, placeholders));
	}

	private static final class ResetTask {
		final MilestoneScope scope;
		final UUID owner;
		final String category;
		final Integer fromMilestone;

		ResetTask(MilestoneScope scope, UUID owner, String category, Integer fromMilestone) {
			this.scope = scope;
			this.owner = owner;
			this.category = category;
			this.fromMilestone = fromMilestone;
		}
	}

	private static final class PendingConfirmation {
		final String fingerprint;
		final long expiresAt;

		PendingConfirmation(String fingerprint, long expiresAt) {
			this.fingerprint = fingerprint;
			this.expiresAt = expiresAt;
		}
	}

	private static final class Target {
		final UUID playerId;
		final String name;
		final UUID clanId;

		private Target(UUID playerId, String name, UUID clanId) {
			this.playerId = playerId;
			this.name = name;
			this.clanId = clanId;
		}

		static Target forPlayer(UUID playerId, String name, UUID clanId) {
			return new Target(playerId, name, clanId);
		}

		static Target forClan(Clan clan) {
			return new Target(null, clan.getName(), clan.getUniqueId());
		}

		UUID ownerId(MilestoneScope scope) {
			if (scope == MilestoneScope.PLAYER) {
				if (playerId == null)
					throw new IllegalStateException("Player target is required for player milestones");
				return playerId;
			}
			if (clanId == null)
				throw new IllegalStateException("Clan target is required for clan milestones");
			return clanId;
		}
	}

	private static final class Category {
		final MilestoneScope scope;
		final String name;
		final String key;

		Category(MilestoneScope scope, String name, String key) {
			this.scope = scope;
			this.name = name;
			this.key = key;
		}
	}
}
