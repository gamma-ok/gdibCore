package me.gdib.core.modules.milestones.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.modules.milestones.gui.MilestonesMenuListener;

/** Opens the milestone navigation GUI. */
public final class MilestonesCommand implements CoreCommand {
	private final MilestonesMenuListener menus;
	private final MilestonesAdminCommand admin;

	public MilestonesCommand(MilestonesMenuListener menus, MilestonesAdminCommand admin) {
		this.menus = menus;
		this.admin = admin;
	}

	@Override
	public String getName() {
		return "milestones";
	}

	@Override
	public String getDescription() {
		return "Open player and clan milestones.";
	}

	@Override
	public String getUsage() {
		return "§cUsage: /milestones [help|check|reset]";
	}

	@Override
	public String getUsage(CommandContext context) {
		if (context != null && context.getArgumentCount() > 0)
			return admin.getUsage(context);
		return getUsage();
	}

	@Override
	public java.util.List<String> tabComplete(CommandContext context) {
		CommandSender sender = context.getSender();
		int count = context.getArgumentCount();
		if (count == 1) {
			java.util.List<String> options = new java.util.ArrayList<>();
			if (sender.hasPermission("gdib.command.milestonesadmin")) options.addAll(java.util.Arrays.asList("help", "check", "reset"));
			return options;
		}
		if (!sender.hasPermission("gdib.command.milestonesadmin")) return java.util.Collections.emptyList();
		return admin.tabComplete(context);
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (context.getArgumentCount() > 0)
			return admin.execute(context);
		if (!(sender instanceof Player)) {
			sender.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		if (!sender.hasPermission("gdib.command.milestones"))
			return CommandResult.NO_PERMISSION;
		menus.openMain((Player) sender);
		return CommandResult.SUCCESS;
	}
}
