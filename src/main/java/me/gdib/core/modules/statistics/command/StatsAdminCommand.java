package me.gdib.core.modules.statistics.command;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.modules.statistics.service.StatsService;

/**
 * Administrative statistics editing with repeat-command confirmation for all mutations.
 */
public final class StatsAdminCommand implements CoreCommand {
	private final StatsService stats;
	private final MessageManager messages;
	private final CoreConfig coreConfig;
	private final Map<String, PendingConfirmation> confirmations = new HashMap<>();

	public StatsAdminCommand(StatsService stats, MessageManager messages, CoreConfig coreConfig) {
		this.stats = stats;
		this.messages = messages;
		this.coreConfig = coreConfig;
	}

	@Override
	public String getName() {
		return "statsadmin";
	}

	@Override
	public String getDescription() {
		return "Manage player statistics.";
	}

	@Override
	public String getUsage() {
		return "/statsadmin <player> <stat> <set|add|remove> <amount>";
	}

	@Override
	public String getUsage(CommandContext context) {
		if (context.getArgumentCount() > 0 && "reset".equalsIgnoreCase(context.getArgument(0)))
			return "/statsadmin reset <player> [stat]";
		return "/statsadmin <player> <stat> <set|add|remove> <amount>";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission("gdib.command.statsadmin"))
			return CommandResult.NO_PERMISSION;
		if (!stats.isReady()) {
			sender.sendMessage(messages.get("statistic.errors.loading"));
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() == 0 || "help".equalsIgnoreCase(context.getArgument(0))) {
			sendHelp(sender);
			return CommandResult.SUCCESS;
		}
		if ("reset".equalsIgnoreCase(context.getArgument(0)))
			return reset(context);
		if (context.getArgumentCount() == 1) {
			sendHelp(sender);
			return CommandResult.SUCCESS;
		}
		return update(context);
	}

	private CommandResult reset(CommandContext context) {
		if (context.getArgumentCount() < 2 || context.getArgumentCount() > 3)
			return CommandResult.USAGE_ERROR;
		String playerName = context.getArgument(1);
		PlayerStats target = findTarget(playerName);
		if (target == null) {
			senderMessage(context.getSender(), "general.player-not-found", "player", playerName);
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() == 3) {
			String stat = normalizeStat(context.getArgument(2));
			if (!isEditable(stat)) {
				senderMessage(context.getSender(), "statistic.errors.invalid-stat", "stat", context.getArgument(2));
				return CommandResult.SUCCESS;
			}
			String fingerprint = "reset-stat:" + target.getUniqueId() + ":" + stat;
			if (!confirm(context.getSender(), fingerprint, "reset " + stat + " of " + target.getName()))
				return CommandResult.SUCCESS;
			stats.reset(target, stat);
			confirmations.remove(senderKey(context.getSender()));
			senderMessage(context.getSender(), "statistic.admin.reset-stat", "stat", display(stat), "player",
					target.getName());
			return CommandResult.SUCCESS;
		}

		String fingerprint = "reset:" + target.getUniqueId();
		if (!confirm(context.getSender(), fingerprint, "reset all statistics of " + target.getName()))
			return CommandResult.SUCCESS;
		stats.resetAll(target);
		confirmations.remove(senderKey(context.getSender()));
		senderMessage(context.getSender(), "statistic.admin.reset", "player", target.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult update(CommandContext context) {
		if (context.getArgumentCount() != 4)
			return CommandResult.USAGE_ERROR;
		String playerName = context.getArgument(0);
		String stat = normalizeStat(context.getArgument(1));
		String action = context.getArgument(2).toLowerCase(Locale.ROOT);
		if (!isEditable(stat)) {
			senderMessage(context.getSender(), "statistic.errors.invalid-stat", "stat", context.getArgument(1));
			return CommandResult.SUCCESS;
		}
		if (!"set".equals(action) && !"add".equals(action) && !"remove".equals(action)) {
			senderMessage(context.getSender(), "statistic.errors.invalid-action", "action", action);
			return CommandResult.SUCCESS;
		}
		long amount;
		try {
			amount = Long.parseLong(context.getArgument(3));
			if (amount < 0)
				throw new NumberFormatException();
		} catch (NumberFormatException exception) {
			senderMessage(context.getSender(), "general.invalid-number", "value", context.getArgument(3));
			return CommandResult.SUCCESS;
		}
		if ("level".equals(stat) && "set".equals(action) && amount < 1) {
			senderMessage(context.getSender(), "general.invalid-number", "value", context.getArgument(3));
			return CommandResult.SUCCESS;
		}

		PlayerStats target = findTarget(playerName);
		if (target == null) {
			senderMessage(context.getSender(), "general.player-not-found", "player", playerName);
			return CommandResult.SUCCESS;
		}

		String fingerprint = "update:" + target.getUniqueId() + ":" + stat + ":" + action + ":" + amount;
		if (!confirm(context.getSender(), fingerprint, action + " " + stat + " for " + target.getName() + " by " + amount))
			return CommandResult.SUCCESS;

		if ("level".equals(stat)) {
			if ("set".equals(action))
				stats.setLevel(target, amount);
			else if ("add".equals(action))
				stats.addLevels(target, amount);
			else
				stats.addLevels(target, -amount);
		} else {
			if ("set".equals(action))
				stats.setStat(target, stat, amount);
			else if ("add".equals(action))
				stats.addStat(target, stat, amount);
			else
				stats.addStat(target, stat, -amount);
		}

		confirmations.remove(senderKey(context.getSender()));
		String path = "statistic.admin."
				+ ("set".equals(action) ? "set-success" : "add".equals(action) ? "add-success" : "remove-success");
		senderMessage(context.getSender(), path, "stat", display(stat), "player", target.getName(), "value",
				String.valueOf(amount));
		return CommandResult.SUCCESS;
	}

	@Override
	public java.util.List<String> tabComplete(CommandContext context) {
		if (!context.getSender().hasPermission("gdib.command.statsadmin"))
			return java.util.Collections.emptyList();
		int count = context.getArgumentCount();
		if (count == 1) {
			java.util.List<String> names = knownPlayers();
			names.add("reset");
			return names;
		}
		if (count == 2) {
			if ("reset".equalsIgnoreCase(context.getArgument(0))) return knownPlayers();
			return java.util.Arrays.asList("kills", "deaths", "assists", "killstreak", "best-killstreak", "level", "koth-captures");
		}
		if (count == 3) {
			if ("reset".equalsIgnoreCase(context.getArgument(0)))
				return java.util.Arrays.asList("kills", "deaths", "assists", "killstreak", "best-killstreak", "level", "koth-captures");
			return java.util.Arrays.asList("set", "add", "remove");
		}
		if (count == 4 && !"reset".equalsIgnoreCase(context.getArgument(0)))
			return java.util.Arrays.asList("set", "add", "remove");
		return java.util.Collections.emptyList();
	}

	private java.util.List<String> knownPlayers() {
		java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
		for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
		for (PlayerStats record : stats.getAll()) names.add(record.getName());
		return new java.util.ArrayList<>(names);
	}

	private boolean confirm(CommandSender sender, String fingerprint, String action) {
        // Console-issued administrative commands are trusted automation (e.g. reward commands).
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
		confirmations.put(key, new PendingConfirmation(fingerprint,
				now + java.util.concurrent.TimeUnit.SECONDS.toNanos(coreConfig.getConfirmationTimeoutSeconds())));
		Map<String, String> placeholders = new HashMap<>();
		placeholders.put("seconds", String.valueOf(coreConfig.getConfirmationTimeoutSeconds()));
		placeholders.put("action", action);
		sender.sendMessage(messages.get("general.confirmation-required", placeholders));
		return false;
	}

	private PlayerStats findTarget(String name) {
		Player online = Bukkit.getPlayerExact(name);
		if (online != null)
			return stats.getOrCreate(online.getUniqueId(), online.getName());
		return stats.findByName(name);
	}

	private boolean isEditable(String stat) {
		return "kills".equals(stat) || "deaths".equals(stat) || "assists".equals(stat) || "killstreak".equals(stat)
				|| "best-killstreak".equals(stat) || "koth-captures".equals(stat) || "level".equals(stat);
	}

	private String normalizeStat(String value) {
		return value.toLowerCase(Locale.ROOT).replace('_', '-');
	}

	private String display(String stat) {
		return stat.replace('-', ' ');
	}

	private void sendHelp(CommandSender sender) {
		for (String line : messages.getList("statistic.admin-help"))
			sender.sendMessage(line);
	}

	private void senderMessage(CommandSender sender, String path, String... pairs) {
		Map<String, String> values = new HashMap<>();
		for (int i = 0; i + 1 < pairs.length; i += 2)
			values.put(pairs[i], pairs[i + 1]);
		sender.sendMessage(messages.get(path, values));
	}

	private String senderKey(CommandSender sender) {
		return sender instanceof Player ? ((Player) sender).getUniqueId().toString() : "console:" + sender.getName();
	}

	private static final class PendingConfirmation {
		private final String fingerprint;
		private final long expiresAt;

		private PendingConfirmation(String fingerprint, long expiresAt) {
			this.fingerprint = fingerprint;
			this.expiresAt = expiresAt;
		}
	}
}
