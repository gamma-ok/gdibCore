package me.gdib.core.modules.staffmode.service;

import java.util.*;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class StaffFreezeService {
	private final Map<UUID, Snapshot> frozen = new HashMap<>();

	public boolean isFrozen(Player p) {
		return p != null && frozen.containsKey(p.getUniqueId());
	}

	public Set<UUID> getFrozen() {
		return Collections.unmodifiableSet(frozen.keySet());
	}

	public boolean freeze(Player staff, Player target) {
		if (staff == null || target == null || staff.equals(target) || isFrozen(target))
			return false;
		Snapshot s = new Snapshot(target, staff.getUniqueId());
		frozen.put(target.getUniqueId(), s);
		target.getInventory().setHelmet(new ItemStack(Material.ICE));
		target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, Integer.MAX_VALUE, 0, false, false), true);
		target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, Integer.MAX_VALUE, 255, false, false), true);
		return true;
	}

	public boolean unfreeze(Player target) {
		if (target == null)
			return false;
		Snapshot s = frozen.remove(target.getUniqueId());
		if (s == null)
			return false;
		restore(target, s);
		return true;
	}

	public Location getFrozenLocation(Player p) {
		Snapshot s = p == null ? null : frozen.get(p.getUniqueId());
		return s == null ? null : s.location.clone();
	}

	public void handleQuit(Player p) {
		if (p == null)
			return;
		Snapshot s = frozen.remove(p.getUniqueId());
		if (s == null)
			return;
		// Do not persist transient frozen state. Restore effects/helmet before Bukkit
		// saves.
		restore(p, s);
	}

	public void clearAll() {
		for (UUID id : new ArrayList<>(frozen.keySet())) {
			Player p = org.bukkit.Bukkit.getPlayer(id);
			Snapshot s = frozen.remove(id);
			if (p != null)
				restore(p, s);
		}
	}

	private void restore(Player p, Snapshot s) {
		p.getInventory().setHelmet(s.helmet == null ? null : s.helmet.clone());
		p.removePotionEffect(PotionEffectType.BLINDNESS);
		p.removePotionEffect(PotionEffectType.SLOW);
		for (PotionEffect effect : s.effects)
			p.addPotionEffect(effect, true);
	}

	private static final class Snapshot {
		final Location location;
		final UUID freezer;
		final ItemStack helmet;
		final Collection<PotionEffect> effects;

		Snapshot(Player p, UUID freezer) {
			this.location = p.getLocation().clone();
			this.freezer = freezer;
			ItemStack h = p.getInventory().getHelmet();
			this.helmet = h == null ? null : h.clone();
			this.effects = new ArrayList<>(p.getActivePotionEffects());
		}
	}
}
