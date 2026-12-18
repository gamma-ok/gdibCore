package me.gdib.core.modules.combat.log;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/**
 * Mutable runtime snapshot for a player currently represented by a combat
 * logger.
 */
final class CombatLogRecord {
	final UUID playerId;
	final String playerName;
	UUID zombieId;
	final Location location;
	Location lastLocation;
	final String worldName;
	final ItemStack[] contents;
	ItemStack[] armor;
	final int heldSlot;
	double health;
	double maxHealth;
	final List<PotionEffect> effects;
	final double combatDurationSeconds;
	long expiresAt;
	boolean deathPending;

	CombatLogRecord(UUID playerId, String playerName, UUID zombieId, Location location, Location lastLocation,
			String worldName, ItemStack[] contents, ItemStack[] armor, int heldSlot, double health, double maxHealth,
			List<PotionEffect> effects, double combatDurationSeconds, long expiresAt, boolean deathPending) {
		this.playerId = playerId;
		this.playerName = playerName;
		this.zombieId = zombieId;
		this.location = location == null ? null : location.clone();
		this.lastLocation = lastLocation == null ? null : lastLocation.clone();
		this.worldName = worldName;
		this.contents = cloneItems(contents);
		this.armor = cloneItems(armor);
		this.heldSlot = heldSlot;
		this.health = health;
		this.maxHealth = maxHealth;
		this.effects = effects == null ? new ArrayList<PotionEffect>() : new ArrayList<>(effects);
		this.combatDurationSeconds = Math.max(1.0D, combatDurationSeconds);
		this.expiresAt = expiresAt;
		this.deathPending = deathPending;
	}

	private static ItemStack[] cloneItems(ItemStack[] items) {
		if (items == null)
			return new ItemStack[0];
		ItemStack[] copy = new ItemStack[items.length];
		for (int i = 0; i < items.length; i++)
			copy[i] = items[i] == null ? null : items[i].clone();
		return copy;
	}
}
