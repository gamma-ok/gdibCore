package me.gdib.core.modules.lunarclient.marker;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import me.gdib.core.modules.lunarclient.integration.ApolloIntegration;
import me.gdib.core.modules.lunarclient.waypoint.LocationMarker;
import me.gdib.core.modules.lunarclient.waypoint.WaypointConfig;
import me.gdib.core.modules.lunarclient.waypoint.WaypointDefinition;

/**
 * Coordinates server-owned location markers and their Apollo representation.
 * The manager is deliberately independent from Spawn, KoTH and other providers.
 */
public final class LocationMarkerManager {
    private final ApolloIntegration apollo;
    private final WaypointConfig configuration;
    private final boolean globalBeamEnabled;
    private final boolean globalWaypointsEnabled;
    private final Map<String, LocationMarker> markers = new LinkedHashMap<>();
    private final Map<UUID, Map<String, SentWaypoint>> sentByViewer = new HashMap<>();

    public LocationMarkerManager(ApolloIntegration apollo, WaypointConfig configuration,
            boolean globalBeamEnabled, boolean globalWaypointsEnabled) {
        if (apollo == null || configuration == null) {
            throw new IllegalArgumentException("Location marker dependencies cannot be null");
        }
        this.apollo = apollo;
        this.configuration = configuration;
        this.globalBeamEnabled = globalBeamEnabled;
        this.globalWaypointsEnabled = globalWaypointsEnabled;
    }

    /** Registers or updates a marker using its matching waypoints.yml definition. */
    public void setLocation(String id, Location location) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Marker id cannot be null or empty");
        }
        String key = id.toLowerCase(java.util.Locale.ROOT);
        WaypointDefinition definition = configuration.get(key);
        if (location == null || definition == null || !definition.isEnabled()) {
            removeLocation(key);
            return;
        }
        markers.put(key, new LocationMarker(definition, location));
        syncOnlinePlayers();
    }

    public void removeLocation(String id) {
        if (id == null) return;
        String key = id.toLowerCase(java.util.Locale.ROOT);
        markers.remove(key);
        syncOnlinePlayers();
    }

    /**
     * Synchronizes registered markers to Lunar players. Called periodically so
     * players are synchronized after Apollo completes its registration handshake.
     */
    public void syncOnlinePlayers() {
        if (!apollo.isWaypointAvailable()) return;

        Set<UUID> activeViewers = new HashSet<>();
        for (Player viewer : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            Object apolloViewer = apollo.getApolloPlayer(viewer.getUniqueId());
            if (apolloViewer == null) continue;

            UUID viewerId = viewer.getUniqueId();
            activeViewers.add(viewerId);
            Map<String, SentWaypoint> sent = sentByViewer.computeIfAbsent(viewerId, key -> new HashMap<>());

            for (Map.Entry<String, LocationMarker> entry : markers.entrySet()) {
                String markerId = entry.getKey();
                LocationMarker marker = entry.getValue();
                WaypointDefinition definition = marker.getDefinition();

                boolean showBeam = globalBeamEnabled && definition.isBeamEnabled();
                boolean showText = globalWaypointsEnabled && definition.isWaypointEnabled();
                boolean highlightBlock = globalWaypointsEnabled && definition.isHighlightBlock();
                if (!showBeam && !showText && !highlightBlock) {
                    removeForViewer(apolloViewer, sent, markerId);
                    continue;
                }

                Location location = marker.getLocation();
                if (location.getWorld() == null || !viewer.getWorld().equals(location.getWorld())) {
                    removeForViewer(apolloViewer, sent, markerId);
                    continue;
                }

                String apiName = definition.getName();
                String snapshot = createSnapshot(marker, apiName, showBeam, showText, highlightBlock);
                SentWaypoint previous = sent.get(markerId);
                if (previous != null && previous.snapshot.equals(snapshot)) {
                    continue;
                }

                if (previous != null) {
                    apollo.removeWaypoint(apolloViewer, previous.apiName);
                }

                boolean displayed = apollo.displayWaypoint(apolloViewer, apiName, location, definition.getColor(),
                        showBeam, showText, definition.isShowDistance(), highlightBlock);
                if (displayed) {
                    sent.put(markerId, new SentWaypoint(snapshot, apiName));
                } else {
                    // Do not cache a failed dispatch as sent. The next sync
                    // cycle can retry after Apollo/client registration settles.
                    sent.remove(markerId);
                }
            }

            // Remove entries whose provider has stopped publishing the marker.
            for (String markerId : new HashSet<>(sent.keySet())) {
                if (!markers.containsKey(markerId)) {
                    removeForViewer(apolloViewer, sent, markerId);
                }
            }
        }

        // Drop disconnected or no-longer-registered Lunar viewers.
        sentByViewer.keySet().retainAll(activeViewers);
    }

    public void shutdown() {
        for (Map.Entry<UUID, Map<String, SentWaypoint>> viewerEntry : sentByViewer.entrySet()) {
            Object apolloViewer = apollo.getApolloPlayer(viewerEntry.getKey());
            if (apolloViewer == null) continue;
            for (SentWaypoint sent : viewerEntry.getValue().values()) {
                apollo.removeWaypoint(apolloViewer, sent.apiName);
            }
        }
        sentByViewer.clear();
        markers.clear();
    }

    public int getMarkerCount() {
        return markers.size();
    }

    private void removeForViewer(Object apolloViewer, Map<String, SentWaypoint> sent, String markerId) {
        SentWaypoint previous = sent.remove(markerId);
        if (previous != null) {
            apollo.removeWaypoint(apolloViewer, previous.apiName);
        }
    }


    private String createSnapshot(LocationMarker marker, String apiName, boolean showBeam, boolean showText,
            boolean highlightBlock) {
        Location location = marker.getLocation();
        WaypointDefinition definition = marker.getDefinition();
        return apiName + "|" + location.getWorld().getName() + "|" + location.getBlockX() + "|"
                + location.getBlockY() + "|" + location.getBlockZ() + "|" + definition.getColor().getRGB()
                + "|" + showBeam + "|" + showText + "|" + definition.isShowDistance()
                + "|" + highlightBlock;
    }

    private static final class SentWaypoint {
        private final String snapshot;
        private final String apiName;

        private SentWaypoint(String snapshot, String apiName) {
            this.snapshot = snapshot;
            this.apiName = apiName;
        }
    }
}
