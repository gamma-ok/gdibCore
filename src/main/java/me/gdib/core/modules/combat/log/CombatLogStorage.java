package me.gdib.core.modules.combat.log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Owns all YAML serialization and persistence of pending CombatLog records. */
final class CombatLogStorage {
	private final Plugin plugin;
	private final File dataFile;

	CombatLogStorage(Plugin plugin) {
		if (plugin == null)
			throw new IllegalArgumentException("Plugin is required");
		this.plugin = plugin;

		File dataDirectory = new File(plugin.getDataFolder(), "data");
		File targetFile = new File(dataDirectory, "combat-logs.yml");
		File legacyFile = new File(plugin.getDataFolder(), "combat-logs.yml");

		if (legacyFile.isFile() && !targetFile.exists()) {
			if ((!dataDirectory.exists() && !dataDirectory.mkdirs()) || !legacyFile.renameTo(targetFile)) {
				plugin.getLogger().warning(
						"CombatLog: could not move legacy combat-logs.yml to the data directory; using the existing file.");
				this.dataFile = legacyFile;
				return;
			}
		}

		this.dataFile = targetFile;
	}

	Map<UUID, CombatLogRecord> load() {
		Map<UUID, CombatLogRecord> records = new HashMap<>();
		YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
		ConfigurationSection entries = yaml.getConfigurationSection("entries");
		if (entries == null)
			return records;

		for (String key : entries.getKeys(false)) {
			try {
				UUID playerId = UUID.fromString(key);
				String path = "entries." + key + ".";
				String worldName = yaml.getString(path + "world");
				World world = worldName == null ? null : Bukkit.getWorld(worldName);
				Location initial = world == null ? null
						: new Location(world, yaml.getDouble(path + "x"), yaml.getDouble(path + "y"),
								yaml.getDouble(path + "z"), (float) yaml.getDouble(path + "yaw"),
								(float) yaml.getDouble(path + "pitch"));
				Location last = world == null ? initial
						: new Location(world, yaml.getDouble(path + "last-x", initial == null ? 0.0D : initial.getX()),
								yaml.getDouble(path + "last-y", initial == null ? 0.0D : initial.getY()),
								yaml.getDouble(path + "last-z", initial == null ? 0.0D : initial.getZ()),
								(float) yaml.getDouble(path + "last-yaw", initial == null ? 0.0D : initial.getYaw()),
								(float) yaml.getDouble(path + "last-pitch",
										initial == null ? 0.0D : initial.getPitch()));

				List<ItemStack> contents = readItems(yaml.getList(path + "inventory"));
				List<ItemStack> armor = readItems(yaml.getList(path + "armor"));
				String zombieString = yaml.getString(path + "zombie");
				UUID zombieId = zombieString == null || zombieString.isEmpty() ? null : UUID.fromString(zombieString);
				List<PotionEffect> effects = readEffects(yaml.getMapList(path + "effects"));
				CombatLogRecord record = new CombatLogRecord(playerId, yaml.getString(path + "name", "Unknown"),
						zombieId, initial, last, worldName, contents.toArray(new ItemStack[0]),
						armor.toArray(new ItemStack[0]), yaml.getInt(path + "held-slot", 0),
						yaml.getDouble(path + "health", 20.0D), yaml.getDouble(path + "max-health", 20.0D), effects,
						yaml.getDouble(path + "combat-duration", 30.0D), yaml.getLong(path + "expires-at"),
						yaml.getBoolean(path + "death-pending", false));
				records.put(playerId, record);
			} catch (Exception exception) {
				plugin.getLogger().log(Level.WARNING, "CombatLog: invalid pending record '" + key + "'.", exception);
			}
		}
		return records;
	}

	void save(Map<UUID, CombatLogRecord> records) {
		YamlConfiguration yaml = new YamlConfiguration();
		for (CombatLogRecord record : records.values()) {
			String path = "entries." + record.playerId + ".";
			yaml.set(path + "name", record.playerName);
			yaml.set(path + "world", record.worldName);
			yaml.set(path + "x", record.location == null ? 0.0D : record.location.getX());
			yaml.set(path + "y", record.location == null ? 0.0D : record.location.getY());
			yaml.set(path + "z", record.location == null ? 0.0D : record.location.getZ());
			yaml.set(path + "yaw", record.location == null ? 0.0F : record.location.getYaw());
			yaml.set(path + "pitch", record.location == null ? 0.0F : record.location.getPitch());
			yaml.set(path + "last-x", record.lastLocation == null ? 0.0D : record.lastLocation.getX());
			yaml.set(path + "last-y", record.lastLocation == null ? 0.0D : record.lastLocation.getY());
			yaml.set(path + "last-z", record.lastLocation == null ? 0.0D : record.lastLocation.getZ());
			yaml.set(path + "last-yaw", record.lastLocation == null ? 0.0F : record.lastLocation.getYaw());
			yaml.set(path + "last-pitch", record.lastLocation == null ? 0.0F : record.lastLocation.getPitch());
			yaml.set(path + "zombie", record.zombieId == null ? "" : record.zombieId.toString());
			yaml.set(path + "expires-at", record.expiresAt);
			yaml.set(path + "death-pending", record.deathPending);
			yaml.set(path + "inventory", asList(record.contents));
			yaml.set(path + "armor", asList(record.armor));
			yaml.set(path + "held-slot", record.heldSlot);
			yaml.set(path + "health", record.health);
			yaml.set(path + "max-health", record.maxHealth);
			List<Map<String, Object>> effectData = new ArrayList<>();
			for (PotionEffect effect : record.effects) {
				Map<String, Object> values = new HashMap<>();
				values.put("type", effect.getType().getName());
				values.put("duration", effect.getDuration());
				values.put("amplifier", effect.getAmplifier());
				values.put("ambient", effect.isAmbient());
				effectData.add(values);
			}
			yaml.set(path + "effects", effectData);
			yaml.set(path + "combat-duration", record.combatDurationSeconds);
		}

		try {
			File parent = dataFile.getParentFile();
			if (parent != null && !parent.exists() && !parent.mkdirs())
				throw new IOException("Could not create plugin data directory");
			yaml.save(dataFile);
		} catch (IOException exception) {
			plugin.getLogger().log(Level.SEVERE, "CombatLog: could not save combat-logs.yml.", exception);
		}
	}

	private List<PotionEffect> readEffects(List<Map<?, ?>> raw) {
		if (raw == null)
			return Collections.emptyList();
		List<PotionEffect> result = new ArrayList<>();
		for (Map<?, ?> values : raw) {
			Object name = values.get("type");
			if (name == null)
				continue;
			PotionEffectType type = PotionEffectType.getByName(String.valueOf(name));
			if (type == null)
				continue;
			int duration = number(values.get("duration"), 0);
			int amplifier = number(values.get("amplifier"), 0);
			boolean ambient = Boolean.parseBoolean(String.valueOf(values.get("ambient")));
			if (duration > 0)
				result.add(new PotionEffect(type, duration, amplifier, ambient));
		}
		return result;
	}

	private int number(Object value, int fallback) {
		return value instanceof Number ? ((Number) value).intValue() : fallback;
	}

	private List<ItemStack> readItems(List<?> raw) {
		if (raw == null)
			return Collections.emptyList();
		List<ItemStack> result = new ArrayList<>();
		for (Object value : raw)
			if (value instanceof ItemStack)
				result.add(((ItemStack) value).clone());
		return result;
	}

	private List<ItemStack> asList(ItemStack[] items) {
		List<ItemStack> result = new ArrayList<>();
		if (items != null)
			for (ItemStack item : items)
				result.add(item == null ? null : item.clone());
		return result;
	}
}
