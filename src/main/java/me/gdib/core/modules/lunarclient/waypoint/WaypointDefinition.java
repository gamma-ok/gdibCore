package me.gdib.core.modules.lunarclient.waypoint;

import java.awt.Color;
import java.util.Objects;

/** Immutable visual configuration for one server-managed waypoint. */
public final class WaypointDefinition {
    private final String id;
    private final boolean enabled;
    private final String name;
    private final Color color;
    private final boolean beamEnabled;
    private final boolean waypointEnabled;
    private final boolean showDistance;
    private final boolean highlightBlock;

    public WaypointDefinition(String id, boolean enabled, String name, Color color,
            boolean beamEnabled, boolean waypointEnabled, boolean showDistance, boolean highlightBlock) {
        this.id = Objects.requireNonNull(id, "Waypoint id cannot be null");
        this.enabled = enabled;
        this.name = Objects.requireNonNull(name, "Waypoint name cannot be null");
        this.color = Objects.requireNonNull(color, "Waypoint color cannot be null");
        this.beamEnabled = beamEnabled;
        this.waypointEnabled = waypointEnabled;
        this.showDistance = showDistance;
        this.highlightBlock = highlightBlock;
    }

    public String getId() { return id; }
    public boolean isEnabled() { return enabled; }
    public String getName() { return name; }
    public Color getColor() { return color; }
    public boolean isBeamEnabled() { return beamEnabled; }
    public boolean isWaypointEnabled() { return waypointEnabled; }
    public boolean isShowDistance() { return showDistance; }
    public boolean isHighlightBlock() { return highlightBlock; }
}
