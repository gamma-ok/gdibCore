package me.gdib.core.utilities.command;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.utilities.service.PlaytimeService;

/** Administrative management of a player's persistent accumulated playtime. */
public final class PlaytimeAdminCommand implements CoreCommand {
    private static final Pattern DURATION_PART = Pattern.compile("(\\d+)([smhd])", Pattern.CASE_INSENSITIVE);
    private final PlaytimeService playtime;
    private final MessageManager messages;
    private final CoreConfig coreConfig;
    private final Map<String, PendingConfirmation> confirmations = new HashMap<>();

    public PlaytimeAdminCommand(PlaytimeService playtime, MessageManager messages, CoreConfig coreConfig) {
        this.playtime = playtime;
        this.messages = messages;
        this.coreConfig = coreConfig;
    }

    @Override public String getName() { return "playtimeadmin"; }
    @Override public String getDescription() { return "Administrate accumulated player playtime."; }
    @Override public String getUsage() { return "§cUsage: /playtimeadmin <player> <set|add|remove> <duration>"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (!sender.hasPermission("gdib.command.playtimeadmin")) return CommandResult.NO_PERMISSION;
        if (context.getArgumentCount() != 3) return CommandResult.USAGE_ERROR;
        if (!playtime.isReady()) {
            sender.sendMessage(messages.get("utilities.playtime.loading"));
            return CommandResult.SUCCESS;
        }

        String playerName = context.getArgument(0);
        String operation = context.getArgument(1).toLowerCase(Locale.ROOT);
        if (!operation.equals("set") && !operation.equals("add") && !operation.equals("remove"))
            return CommandResult.USAGE_ERROR;

        long amount;
        try {
            amount = parseDuration(context.getArgument(2));
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(messages.get("utilities.playtime.admin.invalid-duration"));
            return CommandResult.SUCCESS;
        }

        Player online = Bukkit.getPlayerExact(playerName);
        UUID id;
        String resolvedName;
        if (online != null) {
            id = online.getUniqueId();
            resolvedName = online.getName();
        } else {
            id = playtime.findPlayerIdByName(playerName);
            if (id != null) {
                OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
                resolvedName = offline.getName() == null ? playerName : offline.getName();
            } else {
                OfflinePlayer offline = Bukkit.getOfflinePlayer(playerName);
                if (offline == null || offline.getUniqueId() == null || !offline.hasPlayedBefore()) {
                    sender.sendMessage(messages.get("general.player-not-found",
                            Collections.singletonMap("player", playerName)));
                    return CommandResult.SUCCESS;
                }
                id = offline.getUniqueId();
                resolvedName = offline.getName() == null ? playerName : offline.getName();
            }
        }

        String fingerprint = id + ":" + operation + ":" + amount;
        String action = operation + " " + PlaytimeService.formatDuration(amount) + " playtime for " + resolvedName;
        if (!confirm(sender, fingerprint, action)) return CommandResult.SUCCESS;

        long updated;
        try {
            updated = playtime.modifyPlaytime(id, resolvedName, operation, amount);
        } catch (IllegalStateException exception) {
            sender.sendMessage(messages.get("utilities.playtime.loading"));
            return CommandResult.SUCCESS;
        }

        Map<String, String> values = new HashMap<>();
        values.put("player", resolvedName);
        values.put("operation", operation);
        values.put("playtime", PlaytimeService.formatDuration(updated));
        confirmations.remove(senderKey(sender));
        sender.sendMessage(messages.get("utilities.playtime.admin.updated", values));
        if (online != null) {
            Map<String, String> targetValues = new HashMap<>(values);
            online.sendMessage(messages.get("utilities.playtime.admin.changed", targetValues));
        }
        return CommandResult.SUCCESS;
    }



    @Override
    public java.util.List<String> tabComplete(CommandContext context) {
        if (!context.getSender().hasPermission("gdib.command.playtimeadmin"))
            return Collections.emptyList();
        if (context.getArgumentCount() == 1) {
            java.util.List<String> names = new java.util.ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
            return names;
        }
        if (context.getArgumentCount() == 2) return java.util.Arrays.asList("set", "add", "remove");
        if (context.getArgumentCount() == 3) return java.util.Arrays.asList("30s", "5m", "1h", "1d", "7d");
        return Collections.emptyList();
    }

    private boolean confirm(CommandSender sender, String fingerprint, String action) {
        // Console-issued administrative commands are trusted automation.
        if (!(sender instanceof Player)) return true;

        String key = senderKey(sender);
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
        confirmations.put(key, new PendingConfirmation(fingerprint,
                now + TimeUnit.SECONDS.toNanos(timeout)));
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("seconds", String.valueOf(timeout));
        placeholders.put("action", action);
        sender.sendMessage(messages.get("general.confirmation-required", placeholders));
        return false;
    }

    private String senderKey(CommandSender sender) {
        return sender instanceof Player ? ((Player) sender).getUniqueId().toString()
                : "console:" + sender.getName();
    }

    private static final class PendingConfirmation {
        private final String fingerprint;
        private final long expiresAt;

        private PendingConfirmation(String fingerprint, long expiresAt) {
            this.fingerprint = fingerprint;
            this.expiresAt = expiresAt;
        }
    }

    private static long parseDuration(String input) {
        if (input == null || input.trim().isEmpty()) throw new IllegalArgumentException();
        String value = input.toLowerCase(Locale.ROOT).replace(" ", "");
        Matcher matcher = DURATION_PART.matcher(value);
        int position = 0;
        long total = 0L;
        while (matcher.find()) {
            if (matcher.start() != position) throw new IllegalArgumentException();
            long amount = Long.parseLong(matcher.group(1));
            long multiplier;
            switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
                case "s": multiplier = 1L; break;
                case "m": multiplier = 60L; break;
                case "h": multiplier = 3600L; break;
                case "d": multiplier = 86400L; break;
                default: throw new IllegalArgumentException();
            }
            if (amount > (Long.MAX_VALUE - total) / multiplier) throw new IllegalArgumentException();
            total += amount * multiplier;
            position = matcher.end();
        }
        if (position != value.length() || position == 0) throw new IllegalArgumentException();
        return total;
    }
}
