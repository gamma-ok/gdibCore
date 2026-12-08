package me.gdib.core.modules.spawn.data;

import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import me.gdib.core.common.config.ConfigManager;

/** Persists the configured spawn location in data/spawn.yml. */
public final class SpawnLocationStore {
    private static final String FILE = "data/spawn.yml";
    private final ConfigManager configManager;
    private FileConfiguration configuration;

    public SpawnLocationStore(ConfigManager configManager) {
        this.configManager = Objects.requireNonNull(configManager, "ConfigManager cannot be null");
        this.configuration = configManager.loadConfig(FILE);
    }

    public boolean isSet() {
        Object x = configuration.get("spawn.x");
        Object y = configuration.get("spawn.y");
        Object z = configuration.get("spawn.z");
        return configuration.isString("spawn.world")
                && !configuration.getString("spawn.world", "").trim().isEmpty()
                && x instanceof Number && y instanceof Number && z instanceof Number;
    }

    public Location getLocation() {
        if (!isSet()) return null;
        String worldName = configuration.getString("spawn.world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) return null;
        double x = configuration.getDouble("spawn.x");
        double y = configuration.getDouble("spawn.y");
        double z = configuration.getDouble("spawn.z");
        float yaw = (float) configuration.getDouble("spawn.yaw", 0.0D);
        float pitch = (float) configuration.getDouble("spawn.pitch", 0.0D);
        if (!isFinite(x) || !isFinite(y) || !isFinite(z)
                || !isFinite(yaw) || !isFinite(pitch)) return null;
        return new Location(world, x, y, z, yaw, pitch);
    }

    public boolean isWorldAvailable() {
        return isSet() && Bukkit.getWorld(configuration.getString("spawn.world")) != null;
    }

    public void setLocation(Location location) {
        Objects.requireNonNull(location, "Spawn location cannot be null");
        if (location.getWorld() == null) throw new IllegalArgumentException("Spawn world cannot be null");
        configuration.set("spawn.world", location.getWorld().getName());
        configuration.set("spawn.x", location.getX());
        configuration.set("spawn.y", location.getY());
        configuration.set("spawn.z", location.getZ());
        configuration.set("spawn.yaw", location.getYaw());
        configuration.set("spawn.pitch", location.getPitch());
        configManager.saveConfig(FILE);
    }

    public void unload() {
        if (configManager.isLoaded(FILE)) configManager.unloadConfig(FILE);
        configuration = null;
    }

    private boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
