package me.gdib.core.modules.staffmode.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.*;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.common.message.MessageManager;
import java.util.Collections;
import me.gdib.core.modules.combat.api.CombatService;

public final class StaffModeToggleCommand implements CoreCommand {
	private final StaffModeService service;
	private final String commandName;
	private final MessageManager messages;
	private final CombatService combat;

	public StaffModeToggleCommand(StaffModeService service, String commandName, MessageManager messages,
			CombatService combat) {
		this.service = service;
		this.commandName = commandName;
		this.messages = messages;
		this.combat = combat;
	}

	public String getName() {
		return commandName;
	}

	public String getDescription() {
		return "Toggle StaffMode.";
	}

	public String getUsage() {
		return "§cUsage: /staffmode";
	}

	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player p = (Player) sender;
		if (!service.isInStaffMode(p) && !p.hasPermission("gdib.command.staffmode"))
			return CommandResult.NO_PERMISSION;
		if (!service.isInStaffMode(p) && combat != null && combat.isInCombat(p)) {
			messages.send(p, "combat.command-blocked", Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		if (service.isInStaffMode(p)) {
			service.disable(p);
			messages.send(p, "staffmode.disabled", Collections.<String, String>emptyMap());
		} else {
			if (!service.enable(p)) {
				messages.send(p,
						"&cStaffMode could not be enabled because your recovery data could not be saved. Please contact an administrator.");
				return CommandResult.SUCCESS;
			}
			messages.send(p, "staffmode.enabled", Collections.<String, String>emptyMap());
		}
		return CommandResult.SUCCESS;
	}
}
