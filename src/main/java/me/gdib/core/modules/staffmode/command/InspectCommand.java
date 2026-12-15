package me.gdib.core.modules.staffmode.command;

import java.util.Collections;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.staffmode.service.StaffInspectManager;

public final class InspectCommand implements CoreCommand {
	private final StaffInspectManager inspectManager;
	private final MessageManager messages;

	public InspectCommand(StaffInspectManager inspectManager, MessageManager messages) {
		this.inspectManager = inspectManager;
		this.messages = messages;
	}

	@Override
	public String getName() {
		return "inspect";
	}

	@Override
	public String getDescription() {
		return "Inspect a player's inventory and status.";
	}

	@Override
	public String getUsage() {
		return "§cUsage: /inspect <player>";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player viewer = (Player) sender;
		if (!viewer.hasPermission("gdib.command.inspect"))
			return CommandResult.NO_PERMISSION;
		if (context.getArgumentCount() != 1)
			return CommandResult.USAGE_ERROR;
		String targetName = context.getArgument(0);
		Player target = Bukkit.getPlayerExact(targetName);
		if (target == null) {
			messages.send(viewer, "general.player-not-found", Collections.singletonMap("player", targetName));
			return CommandResult.SUCCESS;
		}
		inspectManager.openInspect(viewer, target);
		return CommandResult.SUCCESS;
	}
}
