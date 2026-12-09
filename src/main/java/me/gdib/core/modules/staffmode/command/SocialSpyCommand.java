package me.gdib.core.modules.staffmode.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.*;
import me.gdib.core.modules.staffmode.service.StaffSocialSpyService;

public final class SocialSpyCommand implements CoreCommand {
	private final StaffSocialSpyService service;

	public SocialSpyCommand(StaffSocialSpyService s) {
		service = s;
	}

	public String getName() {
		return "socialspy";
	}

	public String getDescription() {
		return "Toggle SocialSpy.";
	}

	public String getUsage() {
		return "/socialspy";
	}

	public CommandResult execute(CommandContext c) {
		CommandSender s = c.getSender();
		if (!(s instanceof Player)) {
			s.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player p = (Player) s;
		boolean on = !service.isEnabled(p);
		if (on && !p.hasPermission("gdib.staffmode.socialspy"))
			return CommandResult.NO_PERMISSION;
		service.setEnabled(p, on, true);
		return CommandResult.SUCCESS;
	}
}
