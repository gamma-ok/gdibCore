package me.gdib.core.modules.spawn.service;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import me.gdib.core.common.event.EventBus;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.model.CooldownEndReason;
import me.gdib.core.modules.cooldowns.model.CooldownResult;
import me.gdib.core.modules.cooldowns.permission.CooldownDurationResolution;
import me.gdib.core.modules.cooldowns.service.CooldownService;
import me.gdib.core.modules.spawn.config.SpawnConfig;
import me.gdib.core.modules.spawn.data.SpawnLocationStore;
import me.gdib.core.modules.spawn.event.SpawnLocationChangedEvent;

/** Spawn and exit location use-cases, portal destinations and /spawn warmup. */
public final class SpawnService implements Listener {

    public static final String COOLDOWN_ID = "spawn";

    /** Maximum distance from the configured destination before considering a correction. */
    private static final double PORTAL_TARGET_TOLERANCE_SQUARED = 36.0D;

    /**
     * A stale movement packet leaves the player close to the coordinates from
     * the source dimension. Requiring this additional match avoids pulling back
     * players who have already moved away from the destination legitimately.
     */
    private static final double PORTAL_SOURCE_TOLERANCE_SQUARED = 16.0D;

    private final SpawnLocationStore locationStore;
    private final SpawnConfig configuration;
    private final CooldownService cooldownService;
    private final MessageManager messages;
    private final CombatService combatService;
    private final ModuleContext context;
    private final Set<String> allowedWorlds;
    private final Set<UUID> pendingTeleports = new HashSet<>();
    private boolean closed;

    public SpawnService(SpawnLocationStore locationStore, SpawnConfig configuration, CooldownService cooldownService,
            MessageManager messages, CombatService combatService, ModuleContext context, Set<String> allowedWorlds) {
        if (locationStore == null || configuration == null || cooldownService == null || messages == null) {
            throw new IllegalArgumentException("SpawnService dependencies cannot be null");
        }
        this.locationStore = locationStore;
        this.configuration = configuration;
        this.cooldownService = cooldownService;
        this.messages = messages;
        this.combatService = combatService;
        this.context = java.util.Objects.requireNonNull(context, "ModuleContext cannot be null");
        Set<String> normalized = new HashSet<>();
        if (allowedWorlds != null) {
            for (String world : allowedWorlds) {
                if (world != null) normalized.add(world.toLowerCase(Locale.ROOT));
            }
        }
        this.allowedWorlds = Collections.unmodifiableSet(normalized);
    }

    public boolean isSpawnSet(String dimension) {
        return locationStore.isSpawnSet(dimension);
    }

    public Location getSpawnLocation(String dimension) {
        return locationStore.getSpawnLocation(dimension);
    }

    /** Returns the configured Overworld spawn, retained for existing integrations. */
    public Location getSpawnLocation() {
        return locationStore.getSpawnLocation("world");
    }

    public Location getExitLocation(String dimension) {
        return locationStore.getExitLocation(dimension);
    }

    public boolean setSpawn(Player player, String dimension) {
        ensureOpen();
        if (player == null || !player.isOnline()) return false;
        String normalized = normalizeSpawnDimension(dimension);
        if (normalized == null || !matchesDimension(player.getWorld(), normalized)) return false;
        if (!isWorldAllowed(player.getWorld())) return false;

        locationStore.setSpawnLocation(normalized, player.getLocation());
        publishLocationChanged("spawn-" + normalized, locationStore.getSpawnLocation(normalized));
        messages.send(player, "spawns.set",
                Collections.singletonMap("type", getSpawnDisplayName(normalized)));
        return true;
    }

    public boolean setExit(Player player, String dimension) {
        ensureOpen();
        if (player == null || !player.isOnline()) return false;
        String normalized = normalizeExitDimension(dimension);
        if (normalized == null || !isWorldAllowed(player.getWorld())) return false;

        locationStore.setExitLocation(normalized, player.getLocation());
        publishLocationChanged("exit-" + normalized, locationStore.getExitLocation(normalized));
        messages.send(player, "spawns.set",
                Collections.singletonMap("type", getExitDisplayName(normalized)));
        return true;
    }

    public boolean isWorldAllowed(World world) {
        return world != null && allowedWorlds.contains(world.getName().toLowerCase(Locale.ROOT));
    }

    /** Starts the configured warmup, or teleports immediately for a zero duration. */
    public boolean requestTeleport(Player player) {
        ensureOpen();
        if (player == null || !player.isOnline()) return false;

        if (isInCombat(player)) {
            messages.send(player, "spawns.in-combat", Collections.<String, String>emptyMap());
            return false;
        }

        Location destination = getValidSpawn(player);
        if (destination == null) return false;

        UUID playerId = player.getUniqueId();
        if (pendingTeleports.contains(playerId)) {
            messages.send(player, "spawns.already-teleporting", Collections.<String, String>emptyMap());
            return false;
        }

        CooldownDurationResolution resolution;
        try {
            resolution = cooldownService.resolveDuration(player, COOLDOWN_ID);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            messages.send(player, "spawns.cooldown-unavailable", Collections.<String, String>emptyMap());
            return false;
        }

        double duration = resolution.getDurationSeconds();
        CooldownResult result = cooldownService.startOrRenew(playerId, resolution.getCooldownId(), duration);
        if (result.getStatus() == CooldownResult.Status.UNKNOWN_COOLDOWN
                || result.getStatus() == CooldownResult.Status.DISABLED) {
            messages.send(player, "spawns.cooldown-unavailable", Collections.<String, String>emptyMap());
            return false;
        }

        if (result.getStatus() == CooldownResult.Status.IMMEDIATE) {
            return teleport(player, destination, true);
        }

        pendingTeleports.add(playerId);
        long shownTime = Math.max(1L, (long) Math.ceil(duration));
        messages.send(player, "spawns.teleporting", Collections.singletonMap("time", String.valueOf(shownTime)));
        return true;
    }

    /** Administrative instant teleport retained for /spawn <player>. */
    public boolean teleportOther(Player target) {
        ensureOpen();
        if (target == null || !target.isOnline()) return false;
        if (isInCombat(target)) {
            messages.send(target, "spawns.in-combat", Collections.<String, String>emptyMap());
            return false;
        }
        Location destination = getValidSpawn(target);
        if (destination == null) return false;
        return teleport(target, destination, true);
    }

    public void onCooldownEnded(CooldownEndedEvent event) {
        if (closed || event == null || !COOLDOWN_ID.equalsIgnoreCase(event.getInstance().getCooldownId())) return;
        UUID playerId = event.getInstance().getPlayerId();
        if (!pendingTeleports.remove(playerId)) return;

        Player player = Bukkit.getPlayer(playerId);
        if (event.getReason() == CooldownEndReason.EXPIRED) {
            if (player != null && player.isOnline()) {
                Location destination = getValidSpawn(player);
                if (destination != null) teleport(player, destination, true);
            }
            return;
        }

        if (player != null && player.isOnline()) {
            messages.send(player, "spawns.cancelled", Collections.<String, String>emptyMap());
        }
    }

    /**
     * Applies configured dimension spawns when entering the Nether/End and
     * configured exit destinations when leaving them.
     *
     * The TravelAgent must be disabled for custom destinations. Otherwise,
     * vanilla searches for or creates a portal near event.getTo(), which
     * replaces the exact configured coordinates with a generated portal.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (closed || event.getFrom() == null || event.getFrom().getWorld() == null) return;

        Location from = event.getFrom();
        World.Environment fromEnvironment = from.getWorld().getEnvironment();
        PlayerTeleportEvent.TeleportCause cause = event.getCause();

        String dimensionToEnter = null;
        String dimensionToExit = null;

        if (cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
            if (fromEnvironment == World.Environment.NORMAL) {
                dimensionToEnter = "nether";
            } else if (fromEnvironment == World.Environment.NETHER) {
                dimensionToExit = "nether";
            }
        } else if (cause == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
            if (fromEnvironment == World.Environment.NORMAL) {
                dimensionToEnter = "end";
            } else if (fromEnvironment == World.Environment.THE_END) {
                dimensionToExit = "end";
            }
        }

        if (dimensionToEnter == null && dimensionToExit == null) return;

        Location destination = dimensionToEnter != null
                ? locationStore.getSpawnLocation(dimensionToEnter)
                : locationStore.getExitLocation(dimensionToExit);

        // Missing, unloaded or disallowed destinations intentionally preserve
        // vanilla portal travel instead of trapping or cancelling the player.
        if (destination == null || destination.getWorld() == null
                || !isWorldAllowed(destination.getWorld())) {
            return;
        }

        // On 1.8 portal travel, the Nether entry transition can place the
        // player one block below the configured feet position. Apply a
        // runtime-only vertical correction for this route; keep the stored
        // location and waypoint coordinates unchanged.
        if ("nether".equals(dimensionToEnter)) {
            destination = destination.clone().add(0.0D, 1.0D, 0.0D);
        }

        event.setTo(destination);
        event.useTravelAgent(false);

        // End portal transitions can race with high-frequency movement packets
        // (for example, creative speed from a client mod). Verify the arrival
        // after the dimension change has settled, without changing normal
        // movement or unrelated teleports.
        if (cause == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
            Player player = event.getPlayer();
            Location source = from.clone();
            Location target = destination.clone();
            context.runLater(() -> verifyEndPortalArrival(player, source, target), 2L);
            context.runLater(() -> verifyEndPortalArrival(player, source, target), 5L);
        }
    }

    /**
     * Corrects an End portal arrival only when the player is still in the
     * destination world, is clearly outside the destination tolerance, and
     * remains near the source portal's coordinates. The last condition is
     * important: it distinguishes a stale pre-transition movement packet from
     * a player who has legitimately moved away after arriving.
     */
    private void verifyEndPortalArrival(Player player, Location source, Location target) {
        if (closed || player == null || !player.isOnline() || source == null || target == null
                || target.getWorld() == null) {
            return;
        }

        Location current = player.getLocation();
        if (current.getWorld() == null || !current.getWorld().equals(target.getWorld())) {
            return;
        }

        double targetDistanceSquared = current.distanceSquared(target);
        if (targetDistanceSquared <= PORTAL_TARGET_TOLERANCE_SQUARED) {
            return;
        }

        double sourceDistanceSquared = coordinateDistanceSquared(current, source);
        if (sourceDistanceSquared > PORTAL_SOURCE_TOLERANCE_SQUARED) {
            return;
        }

        player.teleport(target);
    }

    /** Compares coordinates only because source and destination are in different worlds. */
    private double coordinateDistanceSquared(Location first, Location second) {
        double dx = first.getX() - second.getX();
        double dy = first.getY() - second.getY();
        double dz = first.getZ() - second.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (hasPositionChanged(event.getFrom(), event.getTo())) cancelWarmup(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player) cancelWarmup((Player) event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.hasPlayedBefore() && !configuration.isTeleportOnJoin()) return;
        context.runLater(() -> {
            if (!closed && player.isOnline() && !player.hasMetadata("gdib.combatlog.join-restore")
                    && !isInCombat(player)) {
                Location destination = getValidSpawn(player);
                if (destination != null) teleport(player, destination, false);
            }
        }, 2L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (combatService != null) combatService.reset(event.getPlayer());
        Location destination = getValidSpawn(event.getPlayer());
        if (destination != null) event.setRespawnLocation(destination);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        if (pendingTeleports.remove(playerId)) cooldownService.cancel(playerId, COOLDOWN_ID);
    }

    public void shutdown() {
        if (closed) return;
        closed = true;
        EventBus eventBus = context.getService(EventBus.class);
        eventBus.publish(new SpawnLocationChangedEvent("spawn-world", null));
        eventBus.publish(new SpawnLocationChangedEvent("spawn-nether", null));
        eventBus.publish(new SpawnLocationChangedEvent("spawn-end", null));
        eventBus.publish(new SpawnLocationChangedEvent("exit-nether", null));
        eventBus.publish(new SpawnLocationChangedEvent("exit-end", null));
        for (UUID playerId : new HashSet<>(pendingTeleports)) cooldownService.cancel(playerId, COOLDOWN_ID);
        pendingTeleports.clear();
    }

    public boolean isInCombat(Player player) {
        return combatService != null && player != null && combatService.isInCombat(player);
    }

    private void publishLocationChanged(String markerId, Location location) {
        context.getService(EventBus.class).publish(new SpawnLocationChangedEvent(markerId, location));
    }

    private void cancelWarmup(Player player) {
        if (player == null || !pendingTeleports.contains(player.getUniqueId())) return;
        cooldownService.cancel(player.getUniqueId(), COOLDOWN_ID);
    }

    private boolean teleport(Player player, Location destination, boolean notify) {
        if (player == null || destination == null || !player.isOnline()) return false;
        boolean teleported = player.teleport(destination);
        if (!teleported) return false;
        if (configuration.isClearInventory()) {
            player.getInventory().clear();
            player.getInventory().setArmorContents(null);
            player.updateInventory();
        }
        if (notify) messages.send(player, "spawns.teleported", Collections.<String, String>emptyMap());
        return true;
    }

    private Location getValidSpawn(Player requester) {
        if (!locationStore.isSpawnSet("world")) {
            messages.send(requester, "spawns.not-set",
                    Collections.singletonMap("type", "Overworld Spawn"));
            return null;
        }
        Location location = locationStore.getSpawnLocation("world");
        if (location == null) {
            messages.send(requester, "spawns.invalid-world", Collections.<String, String>emptyMap());
            return null;
        }
        return location;
    }

    private boolean matchesDimension(World world, String dimension) {
        if (world == null) return false;
        World.Environment environment = world.getEnvironment();
        if ("world".equals(dimension)) return environment == World.Environment.NORMAL;
        if ("nether".equals(dimension)) return environment == World.Environment.NETHER;
        return environment == World.Environment.THE_END;
    }

    private String normalizeSpawnDimension(String dimension) {
        if (dimension == null) return null;
        String value = dimension.toLowerCase(Locale.ROOT);
        return value.equals("world") || value.equals("nether") || value.equals("end") ? value : null;
    }

    private String normalizeExitDimension(String dimension) {
        if (dimension == null) return null;
        String value = dimension.toLowerCase(Locale.ROOT);
        return value.equals("nether") || value.equals("end") ? value : null;
    }

    private String getSpawnDisplayName(String dimension) {
        if ("nether".equals(dimension)) return "Nether Spawn";
        if ("end".equals(dimension)) return "End Spawn";
        return "Overworld Spawn";
    }

    private String getExitDisplayName(String dimension) {
        return "end".equals(dimension) ? "End Exit" : "Nether Exit";
    }

    private boolean hasPositionChanged(Location from, Location to) {
        if (from.getWorld() == null || to.getWorld() == null) return true;
        if (!from.getWorld().equals(to.getWorld())) return true;
        return from.distanceSquared(to) > 1.0E-4D;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("SpawnService is closed");
    }
}
