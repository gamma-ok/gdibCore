package me.gdib.core.modules.spawn.event;

import org.bukkit.Location;

/** Published when a Spawn or Exit location changes. */
public final class SpawnLocationChangedEvent {
    private final String markerId;
    private final Location location;

    public SpawnLocationChangedEvent(String markerId, Location location) {
        this.markerId = markerId;
        this.location = location == null ? null : location.clone();
    }

    public String getMarkerId() {
        return markerId;
    }

    public Location getLocation() {
        return location == null ? null : location.clone();
    }
}
