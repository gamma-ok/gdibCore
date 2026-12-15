package me.gdib.core.modules.staffmode.listener;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.staffmode.service.StaffFreezeService;
import me.gdib.core.modules.staffmode.service.StaffInspectManager;
import me.gdib.core.modules.staffmode.service.StaffItemManager;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.staffmode.service.StaffRandomTeleportService;
import me.gdib.core.modules.staffmode.service.StaffVanishService;
import me.gdib.core.modules.worlds.service.WorldsService;
import org.bukkit.util.Vector;

/** Handles interactions with the tools provided by StaffMode. */
public final class StaffModeInteractionListener implements Listener {
    private final StaffModeService staff;
    private final StaffItemManager items;
    private final StaffVanishService vanish;
    private final StaffFreezeService freeze;
    private final MessageManager messages;
    private final WorldsService worlds;
    private final CombatService combat;
    private final StaffRandomTeleportService randomTeleport;
    private final StaffInspectManager inspectManager;
    private final StaffListGUI staffListGUI;

    public StaffModeInteractionListener(StaffModeService staff, StaffItemManager items,
            StaffVanishService vanish, StaffFreezeService freeze, MessageManager messages,
            WorldsService worlds, CombatService combat, StaffRandomTeleportService randomTeleport,
            StaffInspectManager inspectManager, StaffListGUI staffListGUI) {
        this.staff = staff;
        this.items = items;
        this.vanish = vanish;
        this.freeze = freeze;
        this.messages = messages;
        this.worlds = worlds;
        this.combat = combat;
        this.randomTeleport = randomTeleport;
        this.inspectManager = inspectManager;
        this.staffListGUI = staffListGUI;
    }

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onInteract(PlayerInteractEvent e) {
		Player p = e.getPlayer();
		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;
		ItemStack hand = e.getItem();
		String id = items.getItemId(hand);
		if (id == null)
			return;
		if (!items.isEnabled(id)) {
			e.setCancelled(true);
			return;
		}
		// Let WorldEdit receive its native wooden-axe selection events.
		if (id.equals("worldedit-axe"))
			return;
		e.setCancelled(true);
		Action a = e.getAction();
		boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
		boolean left = a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK;
		if (id.equals("compass")) {
			if (combat != null && combat.isInCombat(p)) {
				messages.send(p, "combat.command-blocked", Collections.<String, String>emptyMap());
				return;
			}
			if (right)
				phase(p);
			else if (left)
				p.setVelocity(p.getLocation().getDirection().normalize().multiply(1.5));
		} else if (id.equals("randomtp") && right)
			randomTeleport.teleport(p);
		else if (id.equals("vanish") && right) {
			if (!p.hasPermission("gdib.command.vanish")) {
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
				return;
			}
			boolean next = !vanish.isVanished(p);
			if (next && combat != null && combat.isInCombat(p)) {
				messages.send(p, "combat.command-blocked", Collections.<String, String>emptyMap());
				return;
			}
			vanish.setVanished(p, next, true);
		} else if (id.equals("staff-online") && right) {
			if (!p.hasPermission("gdib.command.inspect"))
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
			else
				staffListGUI.open(p);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onEntityInteract(PlayerInteractEntityEvent e) {
		Player p = e.getPlayer();
		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;
		String id = items.getItemId(p.getItemInHand());
		if (id == null || !items.isEnabled(id))
			return;
		if (!(e.getRightClicked() instanceof Player))
			return;
		Player target = (Player) e.getRightClicked();
		if (id.equals("inspect")) {
			e.setCancelled(true);
			if (p.hasPermission("gdib.command.inspect"))
				inspectManager.openInspect(p, target);
			else
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
		}
		if (id.equals("freeze")) {
			e.setCancelled(true);
			toggleFreeze(p, target);
		}
	}

	private void toggleFreeze(Player staffer, Player target) {
		if (!staffer.hasPermission("gdib.command.freeze")) {
			messages.send(staffer, "general.no-permission", Collections.<String, String>emptyMap());
			return;
		}
		if (target.equals(staffer)) {
			messages.send(staffer, "freeze.cannot-freeze-self", Collections.<String, String>emptyMap());
			return;
		}
		if (freeze.isFrozen(target)) {
			freeze.unfreeze(target);
			messages.send(target, "freeze.un-frozen.player", Collections.singletonMap("staff", staffer.getName()));
			Map<String, String> values = new HashMap<>();
			values.put("player", target.getName());
			values.put("staff", staffer.getName());
			messages.send(staffer, "freeze.un-frozen.staff", values);
			notifyStaff("freeze.un-frozen.staff", target.getName(), staffer.getName(), staffer);
			return;
		}
		if (target.hasPermission("gdib.staff")) {
			messages.send(staffer, "freeze.cannot-freeze-staff", Collections.<String, String>emptyMap());
			return;
		}
		freeze.freeze(staffer, target);
		messages.send(target, "freeze.frozen.player", Collections.singletonMap("staff", staffer.getName()));
		Map<String, String> values = new HashMap<>();
		values.put("player", target.getName());
		values.put("staff", staffer.getName());
		messages.send(staffer, "freeze.frozen.staff", values);
		notifyStaff("freeze.frozen.staff", target.getName(), staffer.getName(), staffer);
	}

	private void notifyStaff(String path, String target, String actor, Player actorPlayer) {
		Map<String, String> values = new HashMap<>();
		values.put("player", target);
		values.put("staff", actor);
		String message = messages.get(path, values);
		for (Player online : Bukkit.getOnlinePlayers())
			if (online.hasPermission("gdib.staff") && !online.equals(actorPlayer))
				online.sendMessage(message);
	}
	private void phase(Player p) {
		Location eye = p.getEyeLocation();
		Vector dir = eye.getDirection().normalize();
		for (int i = 1; i <= 20; i++) {
			Location check = eye.clone().add(dir.clone().multiply(i * .5));
			if (check.getBlock().getType() == Material.AIR) {
				Location dest = check.clone();
				dest.setYaw(p.getLocation().getYaw());
				dest.setPitch(p.getLocation().getPitch());
				if (worlds == null || worlds.isWorldAllowed(dest.getWorld()))
					p.teleport(dest);
				return;
			}
		}
		Location dest = eye.clone().add(dir.multiply(2));
		dest.setYaw(p.getLocation().getYaw());
		dest.setPitch(p.getLocation().getPitch());
		if (worlds == null || worlds.isWorldAllowed(dest.getWorld()))
			p.teleport(dest);
	}
}
