package me.gdib.core.modules.staffmode.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.modules.staffmode.service.StaffRandomTeleportService;

public final class RandomTpCommand implements CoreCommand {
	private final StaffRandomTeleportService service;

	public RandomTpCommand(StaffRandomTeleportService service) {
		this.service = service;
	}

	@Override
	public String getName() {
		return "randomtp";
	}

	@Override
	public String getDescription() {
		return "Teleport to a random non-staff player.";
	}

	@Override
	public String getUsage() {
		return "/randomtp";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission("gdib.command.randomtp"))
			return CommandResult.NO_PERMISSION;
		if (!(sender instanceof Player)) {
			sender.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		service.teleport((Player) sender);
		return CommandResult.SUCCESS;
	}
}
