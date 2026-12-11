package me.gdib.core.modules.spawn.config;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

/** Lightweight Spawns settings stored in the root config.yml. */
public final class SpawnConfig {
    private final boolean clearInventory;
    private final boolean teleportOnJoin;

    private SpawnConfig(boolean clearInventory, boolean teleportOnJoin) {
        this.clearInventory = clearInventory;
        this.teleportOnJoin = teleportOnJoin;
    }

    public static SpawnConfig load(FileConfiguration configuration) {
        Objects.requireNonNull(configuration, "Core configuration cannot be null");
        boolean clearInventory = configuration.contains("spawns.clear-inventory")
                ? configuration.getBoolean("spawns.clear-inventory")
                : configuration.getBoolean("spawn.clear-inventory", false);
        boolean teleportOnJoin = configuration.contains("spawns.teleport-on-join")
                ? configuration.getBoolean("spawns.teleport-on-join")
                : configuration.getBoolean("spawn.teleport-on-join", false);
        return new SpawnConfig(clearInventory, teleportOnJoin);
    }

    public boolean isClearInventory() {
        return clearInventory;
    }

    /** Controls reconnects only; first-ever joins are always sent to the Overworld Spawn. */
    public boolean isTeleportOnJoin() {
        return teleportOnJoin;
    }
}
