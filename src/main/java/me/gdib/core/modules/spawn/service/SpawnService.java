package me.gdib.core.modules.spawn.service;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.model.CooldownEndReason;
import me.gdib.core.modules.cooldowns.model.CooldownResult;
import me.gdib.core.modules.cooldowns.permission.CooldownDurationResolution;
import me.gdib.core.modules.cooldowns.service.CooldownService;
import me.gdib.core.modules.spawn.config.SpawnConfig;
import me.gdib.core.modules.spawn.data.SpawnLocationStore;

/** Spawn use-cases and the integration with the shared Cooldowns engine. */
public final class SpawnService implements Listener {

    public static final String COOLDOWN_ID = "spawn";

    private final SpawnLocationStore locationStore;
    private final SpawnConfig configuration;
    private final CooldownService cooldownService;
    private final MessageManager messages;
    private final CombatService combatService;
    private final Plugin plugin;
    private final Set<UUID> pendingTeleports = new HashSet<>();
    private boolean closed;

    public SpawnService(SpawnLocationStore locationStore, SpawnConfig configuration,
            CooldownService cooldownService, MessageManager messages, CombatService combatService, Plugin plugin) {
        if (locationStore == null || configuration == null || cooldownService == null || messages == null) {
            throw new IllegalArgumentException("SpawnService dependencies cannot be null");
        }
        this.locationStore = locationStore;
        this.configuration = configuration;
        this.cooldownService = cooldownService;
        this.messages = messages;
        this.combatService = combatService;
        this.plugin = plugin;
    }

    public boolean isSpawnSet() {
        return locationStore.isSet();
    }

    public boolean setSpawn(Player player) {
        if (player == null || !player.isOnline()) return false;
        locationStore.setLocation(player.getLocation());
        messages.send(player, "spawn.set", Collections.<String, String>emptyMap());
        return true;
    }

    /** Starts the configured warmup, or teleports immediately for a zero duration. */
    public boolean requestTeleport(Player player) {
        ensureOpen();
        if (player == null || !player.isOnline()) return false;

        if (isInCombat(player)) {
            messages.send(player, "spawn.in-combat", Collections.<String, String>emptyMap());
            return false;
        }

        Location destination = getValidSpawn(player);
        if (destination == null) return false;

        UUID playerId = player.getUniqueId();
        if (pendingTeleports.contains(playerId)) {
            messages.send(player, "spawn.already-teleporting", Collections.<String, String>emptyMap());
            return false;
        }

        CooldownDurationResolution resolution;
        try {
            resolution = cooldownService.resolveDuration(player, COOLDOWN_ID);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            messages.send(player, "spawn.cooldown-unavailable", Collections.<String, String>emptyMap());
            return false;
        }

        double duration = resolution.getDurationSeconds();
        CooldownResult result = cooldownService.startOrRenew(playerId, resolution.getCooldownId(), duration);
        if (result.getStatus() == CooldownResult.Status.UNKNOWN_COOLDOWN
                || result.getStatus() == CooldownResult.Status.DISABLED) {
            messages.send(player, "spawn.cooldown-unavailable", Collections.<String, String>emptyMap());
            return false;
        }

        if (result.getStatus() == CooldownResult.Status.IMMEDIATE) {
            return teleport(player, destination, true);
        }

        pendingTeleports.add(playerId);
        long shownTime = Math.max(1L, (long) Math.ceil(duration));
        messages.send(player, "spawn.teleporting",
                Collections.singletonMap("time", String.valueOf(shownTime)));
        return true;
    }

    /** Administrative instant teleport; it does not create a warmup. */
    public boolean teleportOther(Player target) {
        ensureOpen();
        if (target == null || !target.isOnline()) return false;
        if (isInCombat(target)) {
            messages.send(target, "spawn.in-combat", Collections.<String, String>emptyMap());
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
            messages.send(player, "spawn.teleport-cancelled", Collections.<String, String>emptyMap());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (hasPositionChanged(from, to)) {
            cancelWarmup(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player) {
            cancelWarmup((Player) event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // First-ever joins always go to Spawn. On later reconnects the setting decides.
        if (player.hasPlayedBefore() && !configuration.isTeleportOnJoin()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!closed && player.isOnline() && !player.hasMetadata("gdib.combatlog.join-restore")
                    && !isInCombat(player)) {
                Location destination = getValidSpawn(player);
                if (destination != null) teleport(player, destination, false);
            }
        }, 2L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        // Every real respawn uses the configured Spawn. Death always ends combat.
        if (combatService != null) combatService.reset(event.getPlayer());
        Location destination = getValidSpawn(event.getPlayer());
        if (destination != null) event.setRespawnLocation(destination);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        if (pendingTeleports.remove(playerId)) {
            cooldownService.cancel(playerId, COOLDOWN_ID);
        }
    }

    public void shutdown() {
        if (closed) return;
        closed = true;
        for (UUID playerId : new HashSet<>(pendingTeleports)) {
            cooldownService.cancel(playerId, COOLDOWN_ID);
        }
        pendingTeleports.clear();
    }

    public boolean isInCombat(Player player) {
        return combatService != null && player != null && combatService.isInCombat(player);
    }

    public int getPendingTeleportCount() {
        return pendingTeleports.size();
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
        if (notify) messages.send(player, "spawn.teleport", Collections.<String, String>emptyMap());
        return true;
    }

    private Location getValidSpawn(Player requester) {
        if (!locationStore.isSet()) {
            messages.send(requester, "spawn.not-set", Collections.<String, String>emptyMap());
            return null;
        }
        Location location = locationStore.getLocation();
        if (location == null) {
            messages.send(requester, "spawn.invalid-world", Collections.<String, String>emptyMap());
            return null;
        }
        return location;
    }

    private boolean hasPositionChanged(Location from, Location to) {
        if (from.getWorld() == null || to.getWorld() == null) return true;
        if (!from.getWorld().equals(to.getWorld())) return true;
        // PlayerMoveEvent also fires for look-only changes. Compare position only,
        // with a tiny tolerance to ignore insignificant floating-point jitter.
        final double movementThresholdSquared = 1.0E-4D; // 1 cm
        return from.distanceSquared(to) > movementThresholdSquared;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("SpawnService is closed");
    }
}
