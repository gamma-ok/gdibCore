package me.gdib.core.modules.staffmode.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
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
		return "/vanish [player]";
	}

	public CommandResult execute(CommandContext c) {
		CommandSender s = c.getSender();
		if (!(s instanceof Player)) {
			s.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player executor = (Player) s;
		if (c.getArgumentCount() > 1)
			return CommandResult.USAGE_ERROR;

		boolean other = c.getArgumentCount() == 1;
		Player target = executor;
		if (other) {
			if (!executor.hasPermission("gdib.command.vanish.others"))
				return CommandResult.NO_PERMISSION;
			target = org.bukkit.Bukkit.getPlayerExact(c.getArgument(0));
			if (target == null) {
				messages.send(executor, "general.player-not-found",
						Collections.singletonMap("player", c.getArgument(0)));
				return CommandResult.SUCCESS;
			}
		}

		boolean on = !service.isVanished(target);
		if (!other && on && !executor.hasPermission("gdib.command.vanish"))
			return CommandResult.NO_PERMISSION;
		if (on && combat != null && combat.isInCombat(target)) {
			messages.send(executor, "combat.command-blocked", Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		service.setVanished(target, on, false);
		String state = on ? "enabled" : "disabled";
		messages.send(target, "vanish." + state, Collections.<String, String>emptyMap());
		if (other)
			messages.send(executor, "vanish." + state + "-other",
					Collections.singletonMap("target", target.getName()));
		return CommandResult.SUCCESS;
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		if (context.getArgumentCount() != 1)
			return Collections.emptyList();
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player) || !sender.hasPermission("gdib.command.vanish.others"))
			return Collections.emptyList();
		String prefix = context.getArgument(0).toLowerCase(java.util.Locale.ROOT);
		List<String> matches = new ArrayList<>();
		for (Player online : org.bukkit.Bukkit.getOnlinePlayers())
			if (online.getName().toLowerCase(java.util.Locale.ROOT).startsWith(prefix))
				matches.add(online.getName());
		return matches;
	}

}
