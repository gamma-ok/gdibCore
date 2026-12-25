package me.gdib.core.common.combat;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.storage.StorageManager;
import org.bukkit.configuration.file.FileConfiguration;

/** Global, persistent attacker/victim cooldown shared by every PvP progression module. */
public final class AntiFarmingService implements Listener {
    private static final String STORAGE_PREFIX = "combat:anti-farming:";

    private final JavaPlugin plugin;
    private final StorageManager storage;
    private final MessageManager messages;
    private final boolean enabled;
    private final long cooldownMillis;
    private final Map<String, Long> lastAllowedKills = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<PlayerDeathEvent, Boolean> eventDecisions = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile boolean ready;

    public AntiFarmingService(JavaPlugin plugin, StorageManager storage, MessageManager messages,
            FileConfiguration rootConfig) {
        this.plugin = plugin;
        this.storage = storage;
        this.messages = messages;
        this.enabled = rootConfig.getBoolean("modules.anti-farming",
                rootConfig.getBoolean("anti-farming.enabled", true));
        long seconds = Math.max(0L, rootConfig.getLong("anti-farming.cooldown-seconds", 300L));
        this.cooldownMillis = seconds > Long.MAX_VALUE / 1000L ? Long.MAX_VALUE : seconds * 1000L;
        if (enabled) {
            load();
        } else {
            ready = true;
        }
    }

    private void load() {
        CompletableFuture<Map<String, String>> current = storage.loadAll(STORAGE_PREFIX);
        // Migrate the previous Milestones-owned cooldown records without resetting active pairs.
        CompletableFuture<Map<String, String>> legacy = storage.loadAll("milestones:kill-cooldown:");
        current.thenCombine(legacy, (currentRecords, legacyRecords) -> {
            if (currentRecords != null) {
                for (Map.Entry<String, String> entry : currentRecords.entrySet()) {
                    try {
                        lastAllowedKills.put(entry.getKey().substring(STORAGE_PREFIX.length()), Long.parseLong(entry.getValue()));
                    } catch (RuntimeException ignored) { }
                }
            }
            if (legacyRecords != null) {
                for (Map.Entry<String, String> entry : legacyRecords.entrySet()) {
                    String pair = entry.getKey().substring("milestones:kill-cooldown:".length());
                    try {
                        long timestamp = Long.parseLong(entry.getValue());
                        Long existing = lastAllowedKills.get(pair);
                        if (existing == null || timestamp > existing) {
                            lastAllowedKills.put(pair, timestamp);
                            storage.save(STORAGE_PREFIX + pair, String.valueOf(timestamp));
                        }
                    } catch (RuntimeException ignored) { }
                }
            }
            return lastAllowedKills.size();
        }).whenComplete((count, error) -> {
            if (error != null) {
                plugin.getLogger().severe("[AntiFarming] Could not load persistent cooldowns: " + rootMessage(error));
                return;
            }
            ready = true;
            plugin.getLogger().info("[AntiFarming] Loaded " + count + " cooldown record(s).");
        });
    }

    /** Runs before progression listeners and stores one shared decision for this exact death event. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (!enabled || cooldownMillis <= 0L || killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            eventDecisions.put(event, Boolean.TRUE);
            return;
        }
        if (!ready) {
            eventDecisions.put(event, Boolean.FALSE);
            if (killer.isOnline()) killer.sendMessage(messages.get("combat.anti-farming-loading"));
            return;
        }

        String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
        long now = System.currentTimeMillis();
        Long previous = lastAllowedKills.get(pair);
        if (previous != null && now >= previous && now - previous < cooldownMillis) {
            eventDecisions.put(event, Boolean.FALSE);
            if (killer.isOnline()) killer.sendMessage(messages.get("combat.anti-farming-blocked"));
            return;
        }

        // Reserve immediately in memory so two same-tick deaths cannot both pass.
        lastAllowedKills.put(pair, now);
        eventDecisions.put(event, Boolean.TRUE);
        storage.save(STORAGE_PREFIX + pair, String.valueOf(now)).whenComplete((ignored, error) -> {
            if (error != null) plugin.getLogger().severe("[AntiFarming] Could not persist cooldown for " + pair + ": " + rootMessage(error));
        });
        Bukkit.getScheduler().runTask(plugin, () -> eventDecisions.remove(event));
    }

    /** Returns the decision made by the global LOWEST-priority listener. */
    public boolean isAllowed(PlayerDeathEvent event) {
        Boolean allowed = eventDecisions.get(event);
        return allowed == null || allowed.booleanValue();
    }

    /** Prevents damage-derived Statistics progress during an active pair cooldown. */
    public boolean isDamageProgressionAllowed(Player attacker, Player victim) {
        if (!enabled || cooldownMillis <= 0L) return true;
        if (attacker == null || victim == null || attacker.getUniqueId().equals(victim.getUniqueId())) return true;
        if (!ready) return false;
        Long previous = lastAllowedKills.get(attacker.getUniqueId() + ":" + victim.getUniqueId());
        if (previous == null) return true;
        long now = System.currentTimeMillis();
        return now < previous || now - previous >= cooldownMillis;
    }

    public CompletableFuture<Void> shutdown() {
        return CompletableFuture.completedFuture(null);
    }

    private String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
