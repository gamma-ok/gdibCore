package me.gdib.core.modules.staffmode.command;

import java.util.Collections;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.*;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.staffmode.service.StaffFreezeService;


public final class FreezeCommand implements CoreCommand {
	private final StaffModeService staff;
	private final StaffFreezeService freeze;
	private final MessageManager messages;

	public FreezeCommand(StaffModeService s, StaffFreezeService f, MessageManager m) {
		staff = s;
		freeze = f;
		messages = m;
	}

	public String getName() {
		return "freeze";
	}

	public String getDescription() {
		return "Freeze or unfreeze a player.";
	}

	public String getUsage() {
		return "§cUsage: /freeze <player>";
	}

	public CommandResult execute(CommandContext c) {
		CommandSender sender = c.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player p = (Player) sender;
		if (!p.hasPermission("gdib.staffmode.freeze"))
			return CommandResult.NO_PERMISSION;
		if (c.getArgumentCount() != 1)
			return CommandResult.USAGE_ERROR;
		Player target = Bukkit.getPlayerExact(c.getArgument(0));
		if (target == null) {
			messages.send(p, "general.player-not-found", Collections.singletonMap("player", c.getArgument(0)));
			return CommandResult.SUCCESS;
		}
		if (target.equals(p)) {
			messages.send(p, "freeze.cannot-freeze-self", Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		java.util.Map<String, String> values = new java.util.HashMap<>();
		values.put("player", target.getName());
		values.put("staff", p.getName());
		boolean unfreezing = freeze.isFrozen(target);
		if (!unfreezing && target.hasPermission("gdib.staff")) {
			messages.send(p, "freeze.cannot-freeze-staff", Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		if (unfreezing) {
			freeze.unfreeze(target);
			messages.send(target, "freeze.un-frozen.player", Collections.singletonMap("staff", p.getName()));
			messages.send(p, "freeze.un-frozen.staff", values);
		} else {
			freeze.freeze(p, target);
			messages.send(target, "freeze.frozen.player", Collections.singletonMap("staff", p.getName()));
			messages.send(p, "freeze.frozen.staff", values);
		}
		for (Player online : Bukkit.getOnlinePlayers())
			if (online.hasPermission("gdib.staff") && !online.equals(p))
				messages.send(online, unfreezing ? "freeze.un-frozen.staff" : "freeze.frozen.staff", values);
		return CommandResult.SUCCESS;
	}
}
