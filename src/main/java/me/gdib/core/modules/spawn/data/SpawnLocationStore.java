package me.gdib.core.modules.spawn.data;

import java.util.Locale;
import java.util.Objects;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;

/**
 * Persists dimension spawns and dimension exit destinations in data/spawns.yml.
 */
public final class SpawnLocationStore {
    private static final String FILE = "data/spawns.yml";

    private final ConfigManager configManager;
    private FileConfiguration configuration;

    public SpawnLocationStore(ConfigManager configManager) {
        this.configManager = Objects.requireNonNull(configManager, "ConfigManager cannot be null");
        this.configuration = configManager.loadConfig(FILE);
    }

    public boolean isSpawnSet(String dimension) {
        return isLocationSet("spawns." + normalizeDimension(dimension));
    }

    public Location getSpawnLocation(String dimension) {
        return getLocation("spawns." + normalizeDimension(dimension));
    }

    public boolean isExitSet(String dimension) {
        return isLocationSet("exits." + normalizeExitDimension(dimension));
    }

    public Location getExitLocation(String dimension) {
        return getLocation("exits." + normalizeExitDimension(dimension));
    }

    public void setSpawnLocation(String dimension, Location location) {
        setLocation("spawns." + normalizeDimension(dimension), location);
    }

    public void setExitLocation(String dimension, Location location) {
        setLocation("exits." + normalizeExitDimension(dimension), location);
    }

    /** Backwards-compatible Overworld access used by /spawn and WorldsService. */
    public boolean isSet() {
        return isSpawnSet("world");
    }

    /** Backwards-compatible Overworld access used by /spawn and WorldsService. */
    public Location getLocation() {
        return getSpawnLocation("world");
    }

    public boolean isWorldAvailable() {
        return isSet() && getLocation() != null;
    }

    public void unload() {
        if (configManager.isLoaded(FILE)) {
            configManager.unloadConfig(FILE);
        }
        configuration = null;
    }

    private boolean isLocationSet(String path) {
        if (configuration == null) return false;
        Object x = configuration.get(path + ".x");
        Object y = configuration.get(path + ".y");
        Object z = configuration.get(path + ".z");
        String world = configuration.getString(path + ".world", "");
        return world != null && !world.trim().isEmpty()
                && x instanceof Number && y instanceof Number && z instanceof Number;
    }

    private Location getLocation(String path) {
        if (!isLocationSet(path)) return null;
        String worldName = configuration.getString(path + ".world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) return null;

        double x = configuration.getDouble(path + ".x");
        double y = configuration.getDouble(path + ".y");
        double z = configuration.getDouble(path + ".z");
        float yaw = (float) configuration.getDouble(path + ".yaw", 0.0D);
        float pitch = (float) configuration.getDouble(path + ".pitch", 0.0D);
        if (!isFinite(x) || !isFinite(y) || !isFinite(z) || !isFinite(yaw) || !isFinite(pitch)) {
            return null;
        }
        return new Location(world, x, y, z, yaw, pitch);
    }

    private void setLocation(String path, Location location) {
        Objects.requireNonNull(location, "Location cannot be null");
        if (location.getWorld() == null) {
            throw new IllegalArgumentException("Location world cannot be null");
        }
        configuration.set(path + ".world", location.getWorld().getName());
        configuration.set(path + ".x", location.getX());
        configuration.set(path + ".y", location.getY());
        configuration.set(path + ".z", location.getZ());
        configuration.set(path + ".yaw", location.getYaw());
        configuration.set(path + ".pitch", location.getPitch());
        configManager.saveConfig(FILE);
    }

    private String normalizeDimension(String dimension) {
        if (dimension == null) throw new IllegalArgumentException("Dimension cannot be null");
        String value = dimension.toLowerCase(Locale.ROOT);
        if (!value.equals("world") && !value.equals("nether") && !value.equals("end")) {
            throw new IllegalArgumentException("Unknown dimension: " + dimension);
        }
        return value;
    }

    private String normalizeExitDimension(String dimension) {
        String value = normalizeDimension(dimension);
        if (value.equals("world")) throw new IllegalArgumentException("Exit dimension must be nether or end");
        return value;
    }

    private boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
