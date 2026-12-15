package me.gdib.core.modules.combat.log;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import me.gdib.core.kernel.ModuleContext;

/** Owns the combat logger inventory, equipment and durability lifecycle. */
final class CombatLogInventoryManager {
	private final ModuleContext context;
	private final CombatLoggerEquipmentSynchronizer equipmentSynchronizer;
	private final Runnable savePending;
	private final Map<UUID, PendingArmorWear> armorWearTasks = new HashMap<>();

	CombatLogInventoryManager(ModuleContext context, Plugin plugin, Runnable savePending) {
		this.context = java.util.Objects.requireNonNull(context, "ModuleContext cannot be null");
		this.equipmentSynchronizer = new CombatLoggerEquipmentSynchronizer(
				java.util.Objects.requireNonNull(plugin, "Plugin cannot be null"));
		this.savePending = java.util.Objects.requireNonNull(savePending, "Save callback cannot be null");
	}

	void resendEquipment(Zombie zombie) {
		equipmentSynchronizer.resend(zombie);
	}

	boolean ensureEquipment(Zombie zombie, CombatLogRecord record) {
		if (zombie == null || record == null || !zombie.isValid())
			return false;
		boolean changed = false;

		zombie.setBaby(false);
		zombie.setVillager(false);
		zombie.setCanPickupItems(false);
		zombie.setFireTicks(0);

		EntityEquipment equipment = zombie.getEquipment();
		ItemStack[] savedArmor = record.armor;
		ItemStack[] currentArmor = equipment.getArmorContents();

		if (!sameItem(slot(savedArmor, 0), slot(currentArmor, 0))) {
			equipment.setBoots(cloneItem(slot(savedArmor, 0)));
			changed = true;
		}
		if (!sameItem(slot(savedArmor, 1), slot(currentArmor, 1))) {
			equipment.setLeggings(cloneItem(slot(savedArmor, 1)));
			changed = true;
		}
		if (!sameItem(slot(savedArmor, 2), slot(currentArmor, 2))) {
			equipment.setChestplate(cloneItem(slot(savedArmor, 2)));
			changed = true;
		}
		if (!sameItem(slot(savedArmor, 3), slot(currentArmor, 3))) {
			equipment.setHelmet(cloneItem(slot(savedArmor, 3)));
			changed = true;
		}

		ItemStack savedHand = record.heldSlot >= 0 && record.heldSlot < record.contents.length
				? record.contents[record.heldSlot]
				: null;
		if (!sameItem(savedHand, equipment.getItemInHand())) {
			equipment.setItemInHand(cloneItem(savedHand));
			changed = true;
		}

		// gdibCore owns drops and persists the authoritative inventory itself.
		equipment.setItemInHandDropChance(0.0F);
		equipment.setBootsDropChance(0.0F);
		equipment.setLeggingsDropChance(0.0F);
		equipment.setChestplateDropChance(0.0F);
		equipment.setHelmetDropChance(0.0F);

		if (!zombie.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)) {
			zombie.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, Integer.MAX_VALUE, 0, false),
					true);
		}
		return changed;
	}

	ItemStack slot(ItemStack[] items, int index) {
		return items != null && index >= 0 && index < items.length ? items[index] : null;
	}

	boolean sameItem(ItemStack first, ItemStack second) {
		boolean firstEmpty = first == null || first.getType() == Material.AIR;
		boolean secondEmpty = second == null || second.getType() == Material.AIR;
		if (firstEmpty || secondEmpty)
			return firstEmpty && secondEmpty;
		return first.equals(second);
	}

	void queueArmorWear(Zombie zombie, CombatLogRecord record, int wearPoints) {
		UUID zombieId = zombie.getUniqueId();
		PendingArmorWear pendingWear = armorWearTasks.get(zombieId);
		if (pendingWear == null) {
			pendingWear = new PendingArmorWear(cloneItems(zombie.getEquipment().getArmorContents()));
			armorWearTasks.put(zombieId, pendingWear);
		}
		pendingWear.wearPoints += Math.max(1, wearPoints);

		if (pendingWear.taskId < 0) {
			PendingArmorWear scheduled = pendingWear;
			scheduled.taskId = context.runLater(() -> {
				if (armorWearTasks.get(zombieId) != scheduled)
					return;
				armorWearTasks.remove(zombieId);
				scheduled.taskId = -1;
				if (!zombie.isValid())
					return;
				applyPendingArmorWear(zombie, record, scheduled);
			}, 1L);
		}
	}

	void flushArmorWear(Zombie zombie, CombatLogRecord record) {
		if (zombie == null || record == null)
			return;
		PendingArmorWear pendingWear = armorWearTasks.remove(zombie.getUniqueId());
		if (pendingWear == null)
			return;
		if (pendingWear.taskId >= 0)
			context.cancelTask(pendingWear.taskId);
		pendingWear.taskId = -1;
		applyPendingArmorWear(zombie, record, pendingWear);
	}

	void applyPendingArmorWear(Zombie zombie, CombatLogRecord record, PendingArmorWear pendingWear) {
		if (zombie == null || record == null || pendingWear == null)
			return;

		EntityEquipment equipment = zombie.getEquipment();
		ItemStack[] currentArmor = equipment.getArmorContents();
		ItemStack[] updatedArmor = cloneItems(record.armor);
		boolean changed = false;

		for (int slot = 0; slot < 4; slot++) {
			ItemStack saved = slot(updatedArmor, slot);
			ItemStack before = slot(pendingWear.baselineArmor, slot);
			ItemStack current = slot(currentArmor, slot);

			if (saved == null || saved.getType() == Material.AIR)
				continue;

			// A native durability change (or native break) has already happened.
			boolean beforePresent = before != null && before.getType() != Material.AIR;
			boolean currentPresent = current != null && current.getType() != Material.AIR;
			if (beforePresent && !currentPresent) {
				updatedArmor[slot] = null;
				changed = true;
				continue;
			}
			if (beforePresent && currentPresent && sameItemIgnoringDurability(before, current)
					&& current.getDurability() > before.getDurability()) {
				updatedArmor[slot] = cloneItem(current);
				changed = true;
				continue;
			}

			// The live item may be absent because another routine temporarily
			// removed it; use the persistent snapshot as the authoritative item.
			ItemStack worn = cloneItem(saved);
			short maximum = worn.getType().getMaxDurability();
			if (maximum <= 0)
				continue;

			int unbreaking = worn.getEnchantmentLevel(Enchantment.DURABILITY);
			int actualWear = 0;
			for (int point = 0; point < pendingWear.wearPoints; point++) {
				if (unbreaking <= 0 || ThreadLocalRandom.current().nextInt(unbreaking + 1) == 0) {
					actualWear++;
				}
			}
			if (actualWear <= 0)
				continue;

			int nextDamage = worn.getDurability() + actualWear;
			if (nextDamage >= maximum) {
				updatedArmor[slot] = null;
			} else {
				worn.setDurability((short) nextDamage);
				updatedArmor[slot] = worn;
			}
			changed = true;
		}

		if (!changed)
			return;

		record.armor = cloneItems(updatedArmor);
		equipment.setArmorContents(cloneItems(record.armor));
		equipment.setBootsDropChance(0.0F);
		equipment.setLeggingsDropChance(0.0F);
		equipment.setChestplateDropChance(0.0F);
		equipment.setHelmetDropChance(0.0F);
		savePending.run();
		equipmentSynchronizer.resend(zombie);
	}

	boolean sameItemIgnoringDurability(ItemStack first, ItemStack second) {
		boolean firstEmpty = first == null || first.getType() == Material.AIR;
		boolean secondEmpty = second == null || second.getType() == Material.AIR;
		if (firstEmpty || secondEmpty)
			return firstEmpty && secondEmpty;
		if (first.getType() != second.getType())
			return false;
		ItemStack firstCopy = first.clone();
		ItemStack secondCopy = second.clone();
		firstCopy.setDurability((short) 0);
		secondCopy.setDurability((short) 0);
		return firstCopy.isSimilar(secondCopy);
	}

	void damageLoggerWeapon(Zombie zombie, CombatLogRecord record) {
		EntityEquipment equipment = zombie.getEquipment();
		ItemStack weapon = equipment.getItemInHand();
		if (weapon == null || weapon.getType() == Material.AIR)
			return;
		short maximum = weapon.getType().getMaxDurability();
		if (maximum <= 0)
			return;

		int unbreaking = weapon.getEnchantmentLevel(Enchantment.DURABILITY);
		boolean wears;
		if (unbreaking <= 0) {
			wears = true;
		} else {
			wears = ThreadLocalRandom.current().nextInt(unbreaking + 1) == 0;
		}
		if (!wears)
			return;

		int nextDamage = weapon.getDurability() + 1;
		if (nextDamage >= maximum) {
			equipment.setItemInHand(null);
			if (record.heldSlot >= 0 && record.heldSlot < record.contents.length) {
				record.contents[record.heldSlot] = null;
			}
		} else {
			weapon.setDurability((short) nextDamage);
			equipment.setItemInHand(weapon);
			if (record.heldSlot >= 0 && record.heldSlot < record.contents.length) {
				record.contents[record.heldSlot] = cloneItem(weapon);
			}
		}
		savePending.run();
	}

	void dropSavedInventory(Location location, CombatLogRecord record) {
		for (ItemStack item : record.contents)
			if (item != null && item.getType() != Material.AIR)
				location.getWorld().dropItemNaturally(location, item.clone());
		for (ItemStack item : record.armor)
			if (item != null && item.getType() != Material.AIR)
				location.getWorld().dropItemNaturally(location, item.clone());
	}

	void restoreInventory(Player player, CombatLogRecord record) {
		player.getInventory().clear();
		player.getInventory().setArmorContents(new ItemStack[4]);
		for (ItemStack item : record.contents) {
			if (item == null || item.getType() == Material.AIR)
				continue;
			Map<Integer, ItemStack> overflow = player.getInventory().addItem(item.clone());
			for (ItemStack extra : overflow.values())
				player.getWorld().dropItemNaturally(player.getLocation(), extra);
		}
		player.getInventory().setArmorContents(cloneItems(record.armor));
		if (record.heldSlot >= 0 && record.heldSlot < player.getInventory().getSize()) {
			player.getInventory().setHeldItemSlot(record.heldSlot);
		}
		player.updateInventory();
	}

	void shutdown() {
		for (PendingArmorWear wear : armorWearTasks.values()) {
			if (wear.taskId >= 0)
				context.cancelTask(wear.taskId);
		}
		armorWearTasks.clear();
	}

	private ItemStack[] cloneItems(ItemStack[] items) {
		if (items == null)
			return new ItemStack[0];
		ItemStack[] copy = new ItemStack[items.length];
		for (int i = 0; i < items.length; i++)
			copy[i] = cloneItem(items[i]);
		return copy;
	}

	private ItemStack cloneItem(ItemStack item) {
		return item == null ? null : item.clone();
	}

	private static final class PendingArmorWear {
		private final ItemStack[] baselineArmor;
		private int wearPoints;
		private int taskId = -1;

		private PendingArmorWear(ItemStack[] baselineArmor) {
			this.baselineArmor = baselineArmor == null ? new ItemStack[4] : baselineArmor;
		}
	}
}
