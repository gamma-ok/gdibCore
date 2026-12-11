package me.gdib.core.modules.lunarclient.waypoint;

import java.util.Objects;
import org.bukkit.Location;

/** Runtime location paired with its configured visual definition. */
public final class LocationMarker {
    private final WaypointDefinition definition;
    private final Location location;

    public LocationMarker(WaypointDefinition definition, Location location) {
        this.definition = Objects.requireNonNull(definition, "Waypoint definition cannot be null");
        this.location = Objects.requireNonNull(location, "Waypoint location cannot be null").clone();
    }

    public WaypointDefinition getDefinition() { return definition; }
    public Location getLocation() { return location.clone(); }
}
