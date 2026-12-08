package me.gdib.core.modules.cooldowns.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.Bukkit;

import me.gdib.core.common.event.EventBus;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.event.CooldownRenewedEvent;
import me.gdib.core.modules.cooldowns.event.CooldownStartedEvent;
import me.gdib.core.modules.cooldowns.model.CooldownEndReason;
import me.gdib.core.modules.cooldowns.model.CooldownInstance;
import me.gdib.core.modules.cooldowns.model.CooldownResult;
import me.gdib.core.modules.cooldowns.permission.CooldownPermissionResolver;
import me.gdib.core.modules.cooldowns.permission.CooldownDurationResolution;
import org.bukkit.entity.Player;

/**
 * Central timer registry. It stores UUIDs only (never Bukkit Player objects)
 * and uses one shared sweep task to publish expiration events.
 *
 * All mutating operations are main-thread-only because EventBus is main-thread-only.
 */
public final class CooldownService {

    private final Map<UUID, LinkedHashMap<String, CooldownInstance>> active;
    private final Map<String, CooldownsConfig.CooldownDefinition> definitions;
    private final EventBus eventBus;
    private final Logger logger;
    private final CooldownPermissionResolver permissionResolver;
    private long sequence;
    private boolean closed;

    public CooldownService(CooldownsConfig configuration, EventBus eventBus, Logger logger) {
        if (configuration == null || eventBus == null || logger == null)
            throw new IllegalArgumentException("Configuration, EventBus and logger are required");
        this.active = new HashMap<>();
        this.definitions = new HashMap<>(configuration.getCooldowns());
        this.eventBus = eventBus;
        this.logger = logger;
        this.permissionResolver = new CooldownPermissionResolver(configuration);
    }

    /**
     * Starts or renews a configured cooldown using the player's effective
     * permission-based duration. The Player is used only for the permission
     * check; only its UUID is retained by the timer registry.
     */
    public CooldownResult startConfigured(Player player, String cooldownId) {
        ensureMainThread();
        if (player == null) throw new IllegalArgumentException("Player cannot be null");
        CooldownDurationResolution resolution = permissionResolver.resolve(player, cooldownId);
        return startOrRenew(player.getUniqueId(), resolution.getCooldownId(), resolution.getDurationSeconds());
    }

    /** Resolves the configured duration without starting a timer. */
    public CooldownDurationResolution resolveDuration(Player player, String cooldownId) {
        ensureMainThread();
        return permissionResolver.resolve(player, cooldownId);
    }

    public CooldownResult startOrRenew(UUID playerId, String cooldownId, double durationSeconds) {
        ensureMainThread();
        validateKey(playerId, cooldownId);
        if (closed) throw new IllegalStateException("CooldownService is closed");

        String id = normalize(cooldownId);
        CooldownsConfig.CooldownDefinition definition = definitions.get(id);
        if (definition == null) return CooldownResult.of(CooldownResult.Status.UNKNOWN_COOLDOWN, null);
        if (!definition.isEnabled()) return CooldownResult.of(CooldownResult.Status.DISABLED, null);

        long durationNanos = toNanos(durationSeconds);
        LinkedHashMap<String, CooldownInstance> playerEntries = active.get(playerId);
        CooldownInstance previous = playerEntries == null ? null : playerEntries.remove(id);

        if (durationNanos == 0L) {
            if (previous != null) {
                removeEmpty(playerId, playerEntries);
                eventBus.publish(new CooldownEndedEvent(previous, CooldownEndReason.REPLACED));
            }
            return CooldownResult.of(CooldownResult.Status.IMMEDIATE, null);
        }

        long now = System.nanoTime();
        long expiration = now + durationNanos;
        CooldownInstance current = new CooldownInstance(playerId, id, durationNanos,
                now, expiration, ++sequence);

        if (playerEntries == null) {
            playerEntries = new LinkedHashMap<>();
            active.put(playerId, playerEntries);
        }
        playerEntries.put(id, current);

        if (previous == null) {
            eventBus.publish(new CooldownStartedEvent(current));
            return CooldownResult.of(CooldownResult.Status.STARTED, current);
        }

        eventBus.publish(new CooldownRenewedEvent(previous, current));
        return CooldownResult.of(CooldownResult.Status.RENEWED, current);
    }

    public boolean cancel(UUID playerId, String cooldownId) {
        ensureMainThread();
        validateKey(playerId, cooldownId);
        LinkedHashMap<String, CooldownInstance> entries = active.get(playerId);
        if (entries == null) return false;

        CooldownInstance removed = entries.remove(normalize(cooldownId));
        removeEmpty(playerId, entries);
        if (removed == null) return false;

        eventBus.publish(new CooldownEndedEvent(removed, CooldownEndReason.CANCELLED_MANUAL));
        return true;
    }

    public boolean hasActive(UUID playerId, String cooldownId) {
        validateKey(playerId, cooldownId);
        CooldownInstance instance = find(playerId, cooldownId);
        return instance != null && !instance.isExpired();
    }

    public long getRemainingSeconds(UUID playerId, String cooldownId) {
        validateKey(playerId, cooldownId);
        CooldownInstance instance = find(playerId, cooldownId);
        if (instance == null) return 0L;
        long remaining = instance.getRemainingSeconds();
        if (remaining == 0L) expireOne(instance);
        return remaining;
    }

    public CooldownInstance getActive(UUID playerId, String cooldownId) {
        validateKey(playerId, cooldownId);
        CooldownInstance instance = find(playerId, cooldownId);
        if (instance != null && instance.isExpired()) {
            expireOne(instance);
            return null;
        }
        return instance;
    }

    public List<CooldownInstance> getActive(UUID playerId) {
        if (playerId == null) throw new IllegalArgumentException("Player UUID cannot be null");
        LinkedHashMap<String, CooldownInstance> entries = active.get(playerId);
        if (entries == null || entries.isEmpty()) return Collections.emptyList();

        List<CooldownInstance> result = new ArrayList<>();
        for (CooldownInstance instance : new ArrayList<>(entries.values())) {
            if (instance.isExpired()) expireOne(instance);
            else result.add(instance);
        }
        return Collections.unmodifiableList(result);
    }

    public List<CooldownInstance> getAllActive() {
        List<CooldownInstance> result = new ArrayList<>();
        for (UUID playerId : new ArrayList<>(active.keySet())) result.addAll(getActive(playerId));
        return Collections.unmodifiableList(result);
    }

    public int getActiveCount() {
        int count = 0;
        for (LinkedHashMap<String, CooldownInstance> entries : active.values()) count += entries.size();
        return count;
    }

    /** Called by the module's single shared task. */
    public void expireDue() {
        ensureMainThread();
        if (closed || active.isEmpty()) return;

        long now = System.nanoTime();
        List<CooldownInstance> expired = new ArrayList<>();
        for (LinkedHashMap<String, CooldownInstance> entries : active.values()) {
            for (CooldownInstance instance : entries.values()) {
                if (instance.getExpiresAtNanos() - now <= 0L) expired.add(instance);
            }
        }

        for (CooldownInstance instance : expired) expireOne(instance);
    }

    /** Clears all instances without emitting events during module shutdown. */
    public void shutdown() {
        ensureMainThread();
        closed = true;
        active.clear();
    }

    private CooldownInstance find(UUID playerId, String cooldownId) {
        LinkedHashMap<String, CooldownInstance> entries = active.get(playerId);
        return entries == null ? null : entries.get(normalize(cooldownId));
    }

    private void expireOne(CooldownInstance instance) {
        LinkedHashMap<String, CooldownInstance> entries = active.get(instance.getPlayerId());
        if (entries == null) return;
        if (!entries.remove(instance.getCooldownId(), instance)) return;
        removeEmpty(instance.getPlayerId(), entries);
        eventBus.publish(new CooldownEndedEvent(instance, CooldownEndReason.EXPIRED));
    }

    private void removeEmpty(UUID playerId, LinkedHashMap<String, CooldownInstance> entries) {
        if (entries.isEmpty()) active.remove(playerId);
    }

    private long toNanos(double seconds) {
        if (Double.isNaN(seconds) || Double.isInfinite(seconds) || seconds < 0.0D)
            throw new IllegalArgumentException("Cooldown duration must be finite and non-negative");
        if (seconds == 0.0D) return 0L;
        double nanos = seconds * 1_000_000_000.0D;
        if (nanos >= Long.MAX_VALUE / 4.0D)
            throw new IllegalArgumentException("Cooldown duration is too large");
        return Math.max(1L, (long) Math.ceil(nanos));
    }

    private void validateKey(UUID playerId, String cooldownId) {
        if (playerId == null) throw new IllegalArgumentException("Player UUID cannot be null");
        if (cooldownId == null || cooldownId.trim().isEmpty())
            throw new IllegalArgumentException("Cooldown ID cannot be empty");
    }

    private String normalize(String id) { return id.toLowerCase(java.util.Locale.ROOT); }

    private void ensureMainThread() {
        if (!Bukkit.isPrimaryThread())
            throw new IllegalStateException("CooldownService operations must run on the main server thread");
    }
}
