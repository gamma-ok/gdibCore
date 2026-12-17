package me.gdib.core.modules.lunarclient.waypoint;

import java.awt.Color;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.Objects;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;

/** Loads marker presentation definitions from modules/lunar-client/waypoints.yml. */
public final class WaypointConfig {
    public static final String FILE = "modules/lunar-client/waypoints.yml";

    private final Map<String, WaypointDefinition> definitions;

    public WaypointConfig(ConfigManager configManager, Logger logger) {
        Objects.requireNonNull(configManager, "ConfigManager cannot be null");
        Objects.requireNonNull(logger, "Logger cannot be null");

        FileConfiguration configuration = configManager.loadConfig(FILE);
        migrateLegacyDefinitions(configuration, configManager);
        ConfigurationSection section = configuration.getConfigurationSection("waypoints");
        Map<String, WaypointDefinition> loaded = new LinkedHashMap<>();
        Set<String> normalizedNames = new HashSet<>();

        if (section == null) {
            logger.warning("Lunar Client waypoints.yml has no 'waypoints' section. No location markers were loaded.");
            this.definitions = Collections.emptyMap();
            return;
        }

        for (String id : section.getKeys(false)) {
            ConfigurationSection waypoint = section.getConfigurationSection(id);
            if (waypoint == null) {
                logger.warning("Ignoring malformed waypoint '" + id + "': expected a configuration section.");
                continue;
            }

            String name = waypoint.getString("name", id);
            if (name == null || name.trim().isEmpty()) {
                logger.warning("Ignoring waypoint '" + id + "': name cannot be empty.");
                continue;
            }
            boolean enabled = waypoint.getBoolean("enabled", true);
            String normalizedName = name.replaceAll("(?i)&[0-9A-FK-OR]", "").trim().toLowerCase(java.util.Locale.ROOT);
            if (enabled && !normalizedNames.add(normalizedName)) {
                logger.warning("Ignoring waypoint '" + id + "': another enabled waypoint already uses the same display name.");
                continue;
            }

            String rawColor = waypoint.getString("color", "#FFFFFF");
            Color color;
            try {
                color = Color.decode(rawColor);
            } catch (RuntimeException exception) {
                logger.warning("Ignoring waypoint '" + id + "': invalid color '" + rawColor + "'.");
                continue;
            }

            String normalizedId = id.toLowerCase(java.util.Locale.ROOT);
            if (loaded.containsKey(normalizedId)) {
                logger.warning("Ignoring duplicate waypoint id '" + id + "'.");
                continue;
            }
            loaded.put(normalizedId, new WaypointDefinition(
                    id,
                    enabled,
                    name,
                    color,
                    waypoint.getBoolean("beam", true),
                    waypoint.getBoolean("waypoint", true),
                    waypoint.getBoolean("show-distance", true),
                    waypoint.getBoolean("highlight-block", true)));
        }

        this.definitions = Collections.unmodifiableMap(loaded);
        logger.info("Lunar Client waypoint configuration loaded. Definitions: " + definitions.size());
    }


    /**
     * Adds the new Spawns markers to existing waypoints.yml files while
     * preserving user-defined waypoint settings and unrelated markers (KOTH).
     */
    private void migrateLegacyDefinitions(FileConfiguration configuration, ConfigManager configManager) {
        boolean changed = false;
        ConfigurationSection waypoints = configuration.getConfigurationSection("waypoints");
        if (waypoints == null) {
            if (configuration.contains("waypoints")) configuration.set("waypoints", null);
            waypoints = configuration.createSection("waypoints");
            changed = true;
        }

        if (!waypoints.isConfigurationSection("spawn-world")) {
            if (waypoints.contains("spawn-world")) waypoints.set("spawn-world", null);
            ConfigurationSection legacySpawn = waypoints.getConfigurationSection("spawn");
            ConfigurationSection target = waypoints.createSection("spawn-world");
            if (legacySpawn != null) {
                for (String key : legacySpawn.getKeys(false)) {
                    target.set(key, legacySpawn.get(key));
                }
                if ("&aSpawn".equalsIgnoreCase(target.getString("name", ""))) {
                    target.set("name", "Spawn");
                }
            } else {
                setDefaults(target, "Spawn", "#00FF00");
            }
            changed = true;
            if (legacySpawn != null) {
                waypoints.set("spawn", null);
            }
        }

        if (waypoints.isConfigurationSection("spawn-world") && waypoints.isConfigurationSection("spawn")) {
            waypoints.set("spawn", null);
            changed = true;
        }

        changed |= addDefaultWaypoint(waypoints, "spawn-nether", "Nether Spawn", "#FF5555");
        changed |= addDefaultWaypoint(waypoints, "spawn-end", "End Spawn", "#AA55FF");
        changed |= addDefaultWaypoint(waypoints, "exit-nether", "Nether Exit", "#55FFFF");
        changed |= addDefaultWaypoint(waypoints, "exit-end", "End Exit", "#FFFF55");
        changed |= addDefaultWaypoint(waypoints, "clan-rally", "<player>'s rally", "#FFAA00");

        if (changed) {
            configManager.saveConfig(FILE);
        }
    }

    private boolean addDefaultWaypoint(ConfigurationSection waypoints, String id, String name, String color) {
        if (waypoints.isConfigurationSection(id)) return false;
        if (waypoints.contains(id)) waypoints.set(id, null);
        setDefaults(waypoints.createSection(id), name, color);
        return true;
    }

    private void setDefaults(ConfigurationSection section, String name, String color) {
        section.set("enabled", true);
        section.set("name", name);
        section.set("color", color);
        section.set("beam", true);
        section.set("waypoint", true);
        section.set("show-distance", true);
        section.set("highlight-block", true);
    }

    public WaypointDefinition get(String id) {
        if (id == null) return null;
        return definitions.get(id.toLowerCase(java.util.Locale.ROOT));
    }

    public Map<String, WaypointDefinition> getDefinitions() {
        return definitions;
    }
}
