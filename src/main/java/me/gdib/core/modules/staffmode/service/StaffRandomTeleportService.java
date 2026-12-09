package me.gdib.core.modules.staffmode.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.worlds.service.WorldsService;

/** Shared Random TP action used by both the command and StaffMode item. */
public final class StaffRandomTeleportService {
	private final StaffModeService staff;
	private final StaffVanishService vanish;
	private final WorldsService worlds;
	private final CombatService combat;
	private final MessageManager messages;

	public StaffRandomTeleportService(StaffModeService staff, StaffVanishService vanish, WorldsService worlds,
			CombatService combat, MessageManager messages) {
		this.staff = staff;
		this.vanish = vanish;
		this.worlds = worlds;
		this.combat = combat;
		this.messages = messages;
	}

	public boolean teleport(Player player) {
		if (player == null || !player.isOnline())
			return false;
		if (!player.hasPermission("gdib.staffmode.randomtp")) {
			messages.send(player, "general.no-permission", Collections.<String, String>emptyMap());
			return false;
		}
		if (combat != null && combat.isInCombat(player)) {
			messages.send(player, "combat.command-blocked", Collections.<String, String>emptyMap());
			return false;
		}
		List<Player> candidates = new ArrayList<>();
		for (Player target : Bukkit.getOnlinePlayers()) {
			if (target.equals(player) || target.hasPermission("gdib.staff") || staff.isInStaffMode(target)
					|| vanish.isVanished(target))
				continue;
			if (worlds != null && !worlds.isWorldAllowed(target.getWorld()))
				continue;
			candidates.add(target);
		}
		if (candidates.isEmpty()) {
			messages.send(player, "random-tp.no-targets", Collections.<String, String>emptyMap());
			return false;
		}
		Player target = candidates.get(new Random().nextInt(candidates.size()));
		if (!player.teleport(target.getLocation()))
			return false;
		messages.send(player, "random-tp.teleported", Collections.singletonMap("target", target.getName()));
		return true;
	}
}
