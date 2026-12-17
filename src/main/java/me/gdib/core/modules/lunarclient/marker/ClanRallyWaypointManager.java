package me.gdib.core.modules.lunarclient.marker;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanRallyService;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.lunarclient.integration.ApolloIntegration;
import me.gdib.core.modules.lunarclient.waypoint.WaypointDefinition;

/** Sends each clan's active rally waypoint only to that clan's online members. */
public final class ClanRallyWaypointManager {
    private final ApolloIntegration apollo;
    private final ClanService clans;
    private final ClanRallyService rallies;
    private final WaypointDefinition definition;
    private final boolean globalBeamEnabled;
    private final boolean globalWaypointsEnabled;
    private final Map<UUID, SentRally> sentByViewer = new HashMap<>();

    public ClanRallyWaypointManager(ApolloIntegration apollo, ClanService clans, ClanRallyService rallies,
            WaypointDefinition definition, boolean globalBeamEnabled, boolean globalWaypointsEnabled) {
        if (apollo == null || clans == null || rallies == null || definition == null) {
            throw new IllegalArgumentException("Clan rally waypoint dependencies cannot be null");
        }
        this.apollo = apollo;
        this.clans = clans;
        this.rallies = rallies;
        this.definition = definition;
        this.globalBeamEnabled = globalBeamEnabled;
        this.globalWaypointsEnabled = globalWaypointsEnabled;
    }

    /** Periodically reconciles rally state with Lunar Client viewer state. */
    public void syncOnlinePlayers() {
        if (!definition.isEnabled() || !globalBeamEnabled && !globalWaypointsEnabled
                || !apollo.isWaypointAvailable() || !clans.isReady()) {
            return;
        }

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            UUID viewerId = viewer.getUniqueId();
            Object apolloViewer = apollo.getApolloPlayer(viewerId);
            if (apolloViewer == null) continue;

            Clan clan = clans.getClanByMember(viewerId).orElse(null);
            Location rally = clan == null ? null : rallies.get(clan.getUniqueId());
            if (rally == null || rally.getWorld() == null || !viewer.getWorld().equals(rally.getWorld())) {
                remove(viewerId, apolloViewer);
                continue;
            }

            boolean showBeam = globalBeamEnabled && definition.isBeamEnabled();
            boolean showText = globalWaypointsEnabled && definition.isWaypointEnabled();
            boolean highlightBlock = globalWaypointsEnabled && definition.isHighlightBlock();
            if (!showBeam && !showText && !highlightBlock) {
                remove(viewerId, apolloViewer);
                continue;
            }

            String ownerName = rallies.getOwnerName(clan.getUniqueId());
            String waypointName = definition.getName().replace("<player>", ownerName);
            String snapshot = clan.getUniqueId() + "|" + ownerName + "|" + rally.getWorld().getName() + "|"
                    + rally.getBlockX() + "|" + rally.getBlockY() + "|" + rally.getBlockZ()
                    + "|" + showBeam + "|" + showText + "|" + highlightBlock;
            SentRally previous = sentByViewer.get(viewerId);
            if (previous != null && previous.snapshot.equals(snapshot)) continue;
            if (previous != null) apollo.removeWaypoint(apolloViewer, previous.name);

            boolean displayed = apollo.displayWaypoint(apolloViewer, waypointName, rally, definition.getColor(),
                    showBeam, showText, definition.isShowDistance(), highlightBlock);
            if (displayed) sentByViewer.put(viewerId, new SentRally(snapshot, waypointName));
            else sentByViewer.remove(viewerId);
        }

        sentByViewer.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
    }

    public void shutdown() {
        for (Map.Entry<UUID, SentRally> entry : sentByViewer.entrySet()) {
            Object apolloViewer = apollo.getApolloPlayer(entry.getKey());
            if (apolloViewer != null) apollo.removeWaypoint(apolloViewer, entry.getValue().name);
        }
        sentByViewer.clear();
    }

    private void remove(UUID viewerId, Object apolloViewer) {
        SentRally previous = sentByViewer.remove(viewerId);
        if (previous != null) apollo.removeWaypoint(apolloViewer, previous.name);
    }

    private static final class SentRally {
        private final String snapshot;
        private final String name;

        private SentRally(String snapshot, String name) {
            this.snapshot = snapshot;
            this.name = name;
        }
    }
}
