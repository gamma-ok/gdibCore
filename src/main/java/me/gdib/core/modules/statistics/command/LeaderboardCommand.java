package me.gdib.core.modules.statistics.command;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.command.CommandSender;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.statistics.config.StatsConfig;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.modules.statistics.service.StatsService;

public final class LeaderboardCommand implements CoreCommand {
	private final StatsService stats;
	private final StatsConfig config;
	private final MessageManager messages;

	public LeaderboardCommand(StatsService stats, StatsConfig config, MessageManager messages) {
		this.stats = stats;
		this.config = config;
		this.messages = messages;
	}

	@Override
	public String getName() {
		return "leaderboard";
	}

	@Override
	public String getDescription() {
		return "View the top 10 players for a statistic.";
	}

	@Override
	public String getUsage() {
		return "§cUsage: /leaderboard <kills|deaths|assists|kdr|killstreak|best-killstreak|level|koth-captures>";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission("gdib.command.leaderboard"))
			return CommandResult.NO_PERMISSION;
		if (!stats.isReady()) {
			sender.sendMessage(messages.get("statistic.errors.loading"));
			return CommandResult.SUCCESS;
		}
		if (!config.isLeaderboardEnabled()) {
			sender.sendMessage(messages.get("statistic.errors.leaderboard-disabled"));
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() != 1 || "help".equalsIgnoreCase(context.getArgument(0))) {
			sendHelp(sender);
			return CommandResult.SUCCESS;
		}
		String type = context.getArgument(0).toLowerCase(Locale.ROOT).replace('_', '-');
		if (!isAvailable(type)) {
			Map<String, String> values = new HashMap<>();
			values.put("type", type);
			values.put("available", availableTypes());
			sender.sendMessage(messages.get("general.invalid-leaderboard-type", values));
			return CommandResult.SUCCESS;
		}

		List<PlayerStats> top = stats.getLeaderboard(type);
		String entryFormat = messages.get("statistic.leaderboard.entry.format");
		StringBuilder entries = new StringBuilder();
		int position = 1;
		for (PlayerStats record : top) {
			Map<String, String> values = new HashMap<>();
			values.put("pos", String.valueOf(position++));
			values.put("player", record.getName());
			values.put("value", stats.leaderboardValue(record, type));
			String line = entryFormat.replace("{pos}", values.get("pos")).replace("{player}", values.get("player"))
					.replace("{value}", values.get("value"));
			if (entries.length() > 0)
				entries.append('\n');
			entries.append(line);
		}
		if (top.isEmpty())
			entries.append(messages.get("statistic.leaderboard.empty"));

		String displayType = display(type);
		for (String line : messages.getList("statistic.leaderboard.format")) {
			line = line.replace("<type>", displayType);
			if (line.contains("{entries}")) {
				if (top.isEmpty()) {
					sender.sendMessage(line.replace("{entries}", messages.get("statistic.leaderboard.empty")));
				} else {
					for (String entry : entries.toString().split("\\n"))
						sender.sendMessage(entry);
				}
			} else {
				sender.sendMessage(line);
			}
		}
		return CommandResult.SUCCESS;
	}

	private boolean isAvailable(String type) {
		switch (type) {
		case "kills":
			return config.isKillsEnabled();
		case "deaths":
			return config.isDeathsEnabled();
		case "assists":
			return config.isAssistsEnabled();
		case "killstreak":
			return config.isKillstreakEnabled();
		case "best-killstreak":
			return config.isBestKillstreakEnabled();
		case "kdr":
			return config.isKillsEnabled() && config.isDeathsEnabled();
		case "level":
			return true;
		case "koth-captures":
			return config.isKothCapturesEnabled();
		default:
			return false;
		}
	}

	private String availableTypes() {
		List<String> types = new java.util.ArrayList<>();
		if (config.isKillsEnabled())
			types.add("kills");
		if (config.isDeathsEnabled())
			types.add("deaths");
		if (config.isAssistsEnabled())
			types.add("assists");
		if (config.isKillsEnabled() && config.isDeathsEnabled())
			types.add("kdr");
		if (config.isKillstreakEnabled())
			types.add("killstreak");
		if (config.isBestKillstreakEnabled())
			types.add("best-killstreak");
		types.add("level");
		if (config.isKothCapturesEnabled()) types.add("koth-captures");
		return String.join(", ", types);
	}

	private void sendHelp(CommandSender sender) {
		for (String line : messages.getList("statistic.leaderboard-help"))
			sender.sendMessage(line);
	}

	private String display(String type) {
		switch (type) {
		case "kdr":
			return "KDR";
		case "best-killstreak":
			return "Best Killstreak";
		case "koth-captures":
			return "KoTH Captures";
		default:
			return type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1);
		}
	}
	@Override
	public List<String> tabComplete(me.gdib.core.common.command.CommandContext context) {
		if (context.getArgumentCount() != 1 || !context.getSender().hasPermission("gdib.command.leaderboard"))
			return java.util.Collections.emptyList();
		java.util.ArrayList<String> options = new java.util.ArrayList<>();
		if (config.isKillsEnabled()) options.add("kills");
		if (config.isDeathsEnabled()) options.add("deaths");
		if (config.isAssistsEnabled()) options.add("assists");
		if (config.isKillsEnabled() && config.isDeathsEnabled()) options.add("kdr");
		if (config.isKillstreakEnabled()) options.add("killstreak");
		if (config.isBestKillstreakEnabled()) options.add("best-killstreak");
		options.add("level");
		if (config.isKothCapturesEnabled()) options.add("koth-captures");
		return options;
	}

}
