package me.gdib.core.modules.staffmode.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import java.util.Collections;
import me.gdib.core.common.command.*;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.staffmode.service.StaffVanishService;
import me.gdib.core.modules.combat.api.CombatService;

public final class VanishCommand implements CoreCommand {
	private final StaffVanishService service;
	private final CombatService combat;
	private final MessageManager messages;

	public VanishCommand(StaffVanishService s, CombatService c, MessageManager m) {
		service = s;
		combat = c;
		messages = m;
	}

	public String getName() {
		return "vanish";
	}

	public String getDescription() {
		return "Toggle vanish.";
	}

	public String getUsage() {
		return "/vanish";
	}

	public CommandResult execute(CommandContext c) {
		CommandSender s = c.getSender();
		if (!(s instanceof Player)) {
			s.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player p = (Player) s;
		boolean on = !service.isVanished(p);
		if (on && !p.hasPermission("gdib.staffmode.vanish"))
			return CommandResult.NO_PERMISSION;
		if (on && combat != null && combat.isInCombat(p)) {
			messages.send(p, "combat.command-blocked", Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		service.setVanished(p, on, true);
		return CommandResult.SUCCESS;
	}
}
