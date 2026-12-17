package me.gdib.core.modules.lunarclient;

import java.util.Arrays;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.lunarclient.condition.ConditionRegistry;
import me.gdib.core.modules.lunarclient.cps.CpsListener;
import me.gdib.core.modules.lunarclient.cps.CpsTracker;
import me.gdib.core.modules.lunarclient.config.LunarClientConfig;
import me.gdib.core.modules.lunarclient.integration.ApolloIntegration;
import me.gdib.core.modules.lunarclient.marker.LocationMarkerManager;
import me.gdib.core.modules.lunarclient.nametag.FreezeTimeFormatter;
import me.gdib.core.modules.lunarclient.nametag.LunarNametagFormatter;
import me.gdib.core.modules.lunarclient.nametag.LunarNametagUpdater;
import me.gdib.core.modules.lunarclient.nametag.NametagLine;
import me.gdib.core.modules.lunarclient.placeholder.NametagPlaceholderRegistry;
import me.gdib.core.modules.lunarclient.waypoint.WaypointConfig;
import me.gdib.core.modules.spawn.event.SpawnLocationChangedEvent;
import me.gdib.core.modules.spawn.service.SpawnService;
import me.gdib.core.modules.staffmode.service.StaffFreezeService;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.tab.presentation.TabNametagPresentationService;
import me.gdib.core.modules.worlds.service.WorldsService;

/** Lunar Client integrations. Apollo remains an optional runtime dependency. */
public final class LunarClientModule extends AbstractModule {
    private ConditionRegistry conditions;
    private NametagPlaceholderRegistry placeholders;
    private ApolloIntegration apollo;
    private LunarNametagUpdater updater;
    private LocationMarkerManager markerManager;
    private me.gdib.core.modules.lunarclient.marker.ClanRallyWaypointManager rallyWaypointManager;
    private CpsTracker cpsTracker;
    private CpsListener cpsListener;
    private int nametagTaskId = -1;
    private int markerSyncTaskId = -1;
    private int teamViewerTaskId = -1;
    private int rallyWaypointTaskId = -1;
    private me.gdib.core.modules.clans.service.ClanService clanService;

    public LunarClientModule() {
        super(new ModuleDescriptor("lunar-client", "Lunar Client integrations.", Arrays.asList("tab", "staffmode", "clans"),
                true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        LunarClientConfig config = new LunarClientConfig(context, context.getService(CoreConfig.class));
        boolean nametagEnabled = config.isNametagEnabled();
        boolean markerFeaturesEnabled = config.isBeamEnabled() || config.isWaypointsEnabled();
        boolean teamViewerEnabled = config.isTeamViewerEnabled();
        clanService = context.getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
        WaypointConfig waypointConfig = markerFeaturesEnabled
                ? new WaypointConfig(context.getService(ConfigManager.class), context.getPlugin().getLogger())
                : null;

        if (!nametagEnabled && !markerFeaturesEnabled && !teamViewerEnabled) {
            context.getPlugin().getLogger().info("Lunar Client integrations are disabled in modules/lunar-client/config.yml.");
            return;
        }

        if (nametagEnabled) {
            initializeNametag(context);
        }

        if (!Bukkit.getPluginManager().isPluginEnabled(ApolloIntegration.PLUGIN_NAME)) {
            context.getPlugin().getLogger().info("Apollo is not installed; Lunar Client integrations are waiting for Apollo.");
            return;
        }

        apollo = new ApolloIntegration(context.getPlugin(), context.getService(TextFormatter.class));
        if (!apollo.initialize()) {
            return;
        }

        if (nametagEnabled) {
            initializeNametagUpdater(context, config);
        }

        if (markerFeaturesEnabled) {
            initializeLocationMarkers(context, config, waypointConfig);
            initializeClanRallyWaypoints(context, config, waypointConfig);
        }
        if (teamViewerEnabled) {
            me.gdib.core.modules.clans.service.ClanService clans = context
                    .getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
            if (clans == null) {
                context.getPlugin().getLogger().warning("Lunar Client Team Viewer requires the Clans module.");
            } else if (!apollo.isTeamViewerAvailable()) {
                context.getPlugin().getLogger().warning("Lunar Client Team Viewer is disabled because Apollo Team Module is unavailable.");
            } else {
                teamViewerTaskId = context.runTimer(() -> apollo.refreshTeamViewer(clans,
                        new java.awt.Color(0, 255, 85), new java.awt.Color(45, 125, 255)), 1L, 10L);
                context.getPlugin().getLogger().info("Lunar Client Team Viewer enabled: clan members are green and allies are blue.");
            }
        }
    }

    private void initializeClanRallyWaypoints(ModuleContext context, LunarClientConfig config,
            WaypointConfig waypointConfig) {
        me.gdib.core.modules.clans.service.ClanService clans = context
                .getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
        me.gdib.core.modules.clans.service.ClanRallyService rallies = context
                .getOptionalService(me.gdib.core.modules.clans.service.ClanRallyService.class).orElse(null);
        me.gdib.core.modules.lunarclient.waypoint.WaypointDefinition definition = waypointConfig.get("clan-rally");
        if (clans == null || rallies == null || definition == null || !definition.isEnabled()) {
            context.getPlugin().getLogger().warning("Lunar Client clan rally waypoint is unavailable: check the Clans module and waypoints.yml.");
            return;
        }
        if (!apollo.isWaypointAvailable()) {
            context.getPlugin().getLogger().warning("Lunar Client clan rally waypoint is disabled because Apollo Waypoint API is unavailable.");
            return;
        }
        rallyWaypointManager = new me.gdib.core.modules.lunarclient.marker.ClanRallyWaypointManager(
                apollo, clans, rallies, definition, config.isBeamEnabled(), config.isWaypointsEnabled());
        rallyWaypointTaskId = context.runTimer(rallyWaypointManager::syncOnlinePlayers, 1L, 10L);
        context.getPlugin().getLogger().info("Lunar Client clan rally waypoint integration enabled.");
    }

    private void initializeNametag(ModuleContext context) {
        conditions = new ConditionRegistry();
        placeholders = new NametagPlaceholderRegistry();

        StaffModeService staffMode = context.getOptionalService(StaffModeService.class).orElse(null);
        StaffFreezeService freezeService = context.getOptionalService(StaffFreezeService.class).orElse(null);
        WorldsService worlds = context.getOptionalService(WorldsService.class).orElse(null);

        conditions.register("staffmode_active",
                pair -> staffMode != null && staffMode.isInStaffMode(pair.getTarget()));
        conditions.register("staffmode", pair -> staffMode != null
                && staffMode.isInStaffMode(pair.getTarget())
                && pair.getViewer().hasPermission("gdib.staff"));
        conditions.register("buildmode", pair -> worlds != null && worlds.isBuildMode(pair.getTarget()));
        conditions.register("frozen", pair -> freezeService != null && freezeService.isFrozen(pair.getTarget()));
        conditions.register("viewer_staff", pair -> staffMode != null
                && staffMode.isInStaffMode(pair.getViewer())
                && !pair.getViewer().getUniqueId().equals(pair.getTarget().getUniqueId()));
        conditions.register("has_clan", pair -> clanService != null && clanService.isReady()
                && clanService.getClanByMember(pair.getTarget().getUniqueId()).isPresent());

        cpsTracker = new CpsTracker();
        cpsListener = new CpsListener(cpsTracker);
        Bukkit.getPluginManager().registerEvents(cpsListener, context.getPlugin());

        placeholders.register("cps", pair -> Integer.toString(
                cpsTracker.getCps(pair.getTarget().getUniqueId(), System.currentTimeMillis())));
        placeholders.register("freeze_time", pair -> {
            if (freezeService == null) return "0s";
            long elapsed = freezeService.getFrozenDurationMillis(pair.getTarget());
            return elapsed < 0L ? "0s" : FreezeTimeFormatter.format(elapsed);
        });

        context.registerService(ConditionRegistry.class, conditions);
        context.registerService(NametagPlaceholderRegistry.class, placeholders);
    }

    private void initializeNametagUpdater(ModuleContext context, LunarClientConfig config) {
        TabNametagPresentationService tabPresentation = context
                .getOptionalService(TabNametagPresentationService.class).orElse(null);
        if (tabPresentation == null) {
            context.getPlugin().getLogger()
                    .warning("Lunar Client nametag engine is unavailable because TAB presentation service is missing.");
            return;
        }

        LunarNametagFormatter formatter = new LunarNametagFormatter(tabPresentation,
                context.getService(PlaceholderManager.class), conditions, placeholders,
                context.getService(TextFormatter.class));
        context.registerService(LunarNametagFormatter.class, formatter);

        List<NametagLine> lines = config.getNametagLines();
        updater = new LunarNametagUpdater(apollo, formatter, lines);
        nametagTaskId = context.runTimer(updater, 1L, 2L);
        context.getPlugin().getLogger().info("Lunar Client nametag integration enabled through Apollo.");
    }

    private void initializeLocationMarkers(ModuleContext context, LunarClientConfig config,
            WaypointConfig waypointConfig) {
        if (!apollo.isWaypointAvailable()) {
            context.getPlugin().getLogger().warning("Lunar Client location markers are disabled because Apollo Waypoint API is unavailable.");
            return;
        }

        markerManager = new LocationMarkerManager(apollo, waypointConfig,
                config.isBeamEnabled(), config.isWaypointsEnabled());
        context.registerService(LocationMarkerManager.class, markerManager);

        SpawnService spawnService = context.getOptionalService(SpawnService.class).orElse(null);
        if (spawnService != null) {
            markerManager.setLocation("spawn-world", spawnService.getSpawnLocation("world"));
            markerManager.setLocation("spawn-nether", spawnService.getSpawnLocation("nether"));
            markerManager.setLocation("spawn-end", spawnService.getSpawnLocation("end"));
            markerManager.setLocation("exit-nether", spawnService.getExitLocation("nether"));
            markerManager.setLocation("exit-end", spawnService.getExitLocation("end"));

            context.subscribe(SpawnLocationChangedEvent.class, event -> {
                if (event != null) {
                    markerManager.setLocation(event.getMarkerId(), event.getLocation());
                }
            });
        }

        // Poll for Apollo registration completion; PlayerJoinEvent occurs before
        // the Lunar Client handshake is guaranteed to be complete.
        markerSyncTaskId = context.runTimer(markerManager::syncOnlinePlayers, 1L, 10L);
        context.getPlugin().getLogger().info("Lunar Client location marker system initialized. Configured markers: "
                + waypointConfig.getDefinitions().size() + ", active locations: " + markerManager.getMarkerCount());
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (updater != null) {
            updater.resetAll();
            updater = null;
        }
        if (markerManager != null) {
            markerManager.shutdown();
            markerManager = null;
        }
        if (rallyWaypointManager != null) {
            rallyWaypointManager.shutdown();
            rallyWaypointManager = null;
        }

        if (nametagTaskId >= 0) {
            context.cancelTask(nametagTaskId);
            nametagTaskId = -1;
        }
        if (markerSyncTaskId >= 0) {
            context.cancelTask(markerSyncTaskId);
            markerSyncTaskId = -1;
        }
        if (teamViewerTaskId >= 0) {
            context.cancelTask(teamViewerTaskId);
            teamViewerTaskId = -1;
        }
        if (rallyWaypointTaskId >= 0) {
            context.cancelTask(rallyWaypointTaskId);
            rallyWaypointTaskId = -1;
        }

        if (cpsListener != null) {
            HandlerList.unregisterAll(cpsListener);
            cpsListener = null;
        }
        if (cpsTracker != null) {
            cpsTracker.clear();
            cpsTracker = null;
        }

        context.unregisterService(LocationMarkerManager.class);
        context.unregisterService(LunarNametagFormatter.class);
        context.unregisterService(ConditionRegistry.class);
        context.unregisterService(NametagPlaceholderRegistry.class);

        if (conditions != null) conditions.clear();
        if (placeholders != null) placeholders.clear();
        conditions = null;
        placeholders = null;
        apollo = null;
        clanService = null;
    }
}
