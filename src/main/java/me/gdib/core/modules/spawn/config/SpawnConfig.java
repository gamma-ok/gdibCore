package me.gdib.core.modules.spawn.config;

import java.util.Objects;
import org.bukkit.configuration.file.FileConfiguration;

/** Lightweight Spawn settings stored in the root config.yml. */
public final class SpawnConfig {
    private final boolean clearInventory;
    private final boolean teleportOnJoin;

    private SpawnConfig(boolean clearInventory, boolean teleportOnJoin) {
        this.clearInventory = clearInventory;
        this.teleportOnJoin = teleportOnJoin;
    }

    public static SpawnConfig load(FileConfiguration configuration) {
        Objects.requireNonNull(configuration, "Core configuration cannot be null");
        return new SpawnConfig(configuration.getBoolean("spawn.clear-inventory", false),
                configuration.getBoolean("spawn.teleport-on-join", false));
    }

    public boolean isClearInventory() { return clearInventory; }
    /** Controls reconnects only; first-ever joins are always sent to Spawn. */
    public boolean isTeleportOnJoin() { return teleportOnJoin; }
}
