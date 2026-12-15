package me.gdib.core.modules.combat.log;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;

import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Owns health and potion-effect snapshots for combat logger entities. */
final class CombatLogVitalsManager {
	private final Plugin plugin;

	CombatLogVitalsManager(Plugin plugin) {
		this.plugin = Objects.requireNonNull(plugin, "Plugin cannot be null");
	}

	Snapshot capture(Player player) {
		Objects.requireNonNull(player, "Player cannot be null");
		double maxHealth = Math.max(1.0D, player.getMaxHealth());
		double health = Math.max(0.5D, Math.min(player.getHealth(), maxHealth));
		List<PotionEffect> effects = new ArrayList<>(player.getActivePotionEffects());
		return new Snapshot(health, maxHealth, effects);
	}

	void applyToLogger(Player player, Zombie zombie, Snapshot snapshot) {
		if (player == null || zombie == null || snapshot == null)
			return;
		try {
			zombie.setMaxHealth(snapshot.maxHealth);
			for (PotionEffect effect : snapshot.effects) {
				zombie.addPotionEffect(new PotionEffect(effect.getType(), effect.getDuration(), effect.getAmplifier(),
						effect.isAmbient()), true);
			}
			// Apply after the player's effects so sunlight protection remains active.
			zombie.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, Integer.MAX_VALUE, 0, false),
					true);
			zombie.setHealth(Math.max(0.5D, Math.min(snapshot.health, zombie.getMaxHealth())));
		} catch (RuntimeException exception) {
			plugin.getLogger().log(Level.WARNING,
					"CombatLog: could not fully copy health/effects for " + player.getName() + ".", exception);
		}
	}

	void syncFromLogger(Zombie zombie, CombatLogRecord record) {
		if (zombie == null || record == null)
			return;
		record.health = Math.max(0.0D, zombie.getHealth());
		record.maxHealth = Math.max(1.0D, zombie.getMaxHealth());
		record.effects.clear();
		record.effects.addAll(zombie.getActivePotionEffects());
	}

	void restoreToPlayer(Player player, CombatLogRecord record) {
		if (player == null || record == null)
			return;
		try {
			for (PotionEffect active : new ArrayList<>(player.getActivePotionEffects())) {
				player.removePotionEffect(active.getType());
			}
			for (PotionEffect effect : record.effects) {
				player.addPotionEffect(new PotionEffect(effect.getType(), effect.getDuration(), effect.getAmplifier(),
						effect.isAmbient()), true);
			}
			double max = Math.max(1.0D, Math.min(record.maxHealth, player.getMaxHealth()));
			double health = Math.max(0.5D, Math.min(record.health, max));
			player.setHealth(health);
		} catch (RuntimeException exception) {
			plugin.getLogger().log(Level.WARNING,
					"CombatLog: could not restore final health/effects for " + player.getName() + ".", exception);
		}
	}

	static final class Snapshot {
		private final double health;
		private final double maxHealth;
		private final List<PotionEffect> effects;

		private Snapshot(double health, double maxHealth, List<PotionEffect> effects) {
			this.health = health;
			this.maxHealth = maxHealth;
			this.effects = new ArrayList<>(effects);
		}

		double getHealth() {
			return health;
		}

		double getMaxHealth() {
			return maxHealth;
		}

		List<PotionEffect> getEffects() {
			return new ArrayList<>(effects);
		}
	}
}
