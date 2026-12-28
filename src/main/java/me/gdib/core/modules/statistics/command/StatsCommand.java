package me.gdib.core.modules.statistics.command;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.modules.statistics.service.StatsService;

public final class StatsCommand implements CoreCommand {
	private final StatsService stats;
	private final MessageManager messages;

	public StatsCommand(StatsService stats, MessageManager messages) {
		this.stats = stats;
		this.messages = messages;
	}

	@Override
	public String getName() {
		return "statistics";
	}

	@Override
	public String getDescription() {
		return "View PvP statistics.";
	}

	@Override
	public String getUsage() {
		return "§cUsage: /statistics [player]";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!stats.isReady()) {
			sender.sendMessage(messages.get("statistic.errors.loading"));
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() > 1)
			return CommandResult.USAGE_ERROR;

		Player target;
		if (context.getArgumentCount() == 0) {
			if (!(sender instanceof Player)) {
				sender.sendMessage(messages.get("general.player-only"));
				return CommandResult.SUCCESS;
			}
			if (!sender.hasPermission("gdib.command.statistics"))
				return CommandResult.NO_PERMISSION;
			target = (Player) sender;
		} else {
			if (!sender.hasPermission("gdib.command.statistics.others"))
				return CommandResult.NO_PERMISSION;
			String name = context.getArgument(0);
			target = Bukkit.getPlayerExact(name);
			PlayerStats record = target == null ? stats.findByName(name)
					: stats.getOrCreate(target.getUniqueId(), target.getName());
			if (record == null) {
				sender.sendMessage(
						messages.get("general.player-not-found", java.util.Collections.singletonMap("player", name)));
				return CommandResult.SUCCESS;
			}
			sendStats(sender, record);
			return CommandResult.SUCCESS;
		}

		PlayerStats record = stats.getOrCreate(target.getUniqueId(), target.getName());
		sendStats(sender, record);
		return CommandResult.SUCCESS;
	}

	private void sendStats(CommandSender sender, PlayerStats record) {
		for (String configured : messages.getList("statistic.format")) {
			String line = messages.format(configured, java.util.Collections.singletonMap("player", record.getName()));
			line = replacePlaceholders(line, record);
			sender.sendMessage(line);
		}
	}

	private String replacePlaceholders(String line, PlayerStats record) {
		String[] keys = { "kills", "deaths", "assists", "kdr", "killstreak", "best_killstreak", "level", "next_level",
				"level_progress", "level_progress_bar", "xp", "level_xp", "level_xp_required", "xp_to_next",
				"level_tag", "koth_captures" };
		for (String key : keys)
			line = line.replace("<" + key + ">", stats.getPlaceholder(record, key));
		return line;
	}
}
