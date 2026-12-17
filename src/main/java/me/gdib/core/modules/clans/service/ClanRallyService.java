package me.gdib.core.modules.clans.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/** In-memory clan rally points with automatic expiration. */
public final class ClanRallyService {
    private final Plugin plugin;
    private final Map<UUID, Rally> rallies = new HashMap<>();

    public ClanRallyService(Plugin plugin) {
        this.plugin = plugin;
    }

    public void set(UUID clanId, Location location, int durationSeconds, String ownerName, Runnable onExpire) {
        Rally previous = rallies.remove(clanId);
        if (previous != null && previous.taskId >= 0) Bukkit.getScheduler().cancelTask(previous.taskId);
        long expiresAt = System.currentTimeMillis() + durationSeconds * 1000L;
        int taskId = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Rally current = rallies.get(clanId);
            if (current != null && current.expiresAt == expiresAt) {
                rallies.remove(clanId);
                if (onExpire != null) onExpire.run();
            }
        }, durationSeconds * 20L).getTaskId();
        rallies.put(clanId, new Rally(location.clone(), expiresAt, taskId, ownerName));
    }

    public Location get(UUID clanId) {
        Rally rally = rallies.get(clanId);
        if (rally == null) return null;
        if (System.currentTimeMillis() >= rally.expiresAt) {
            rallies.remove(clanId);
            return null;
        }
        return rally.location.clone();
    }

    public String getOwnerName(UUID clanId) {
        Rally rally = rallies.get(clanId);
        if (rally == null) return "Unknown";
        if (System.currentTimeMillis() >= rally.expiresAt) {
            rallies.remove(clanId);
            return "Unknown";
        }
        return rally.ownerName;
    }

    public void remove(UUID clanId) {
        Rally rally = rallies.remove(clanId);
        if (rally != null && rally.taskId >= 0) Bukkit.getScheduler().cancelTask(rally.taskId);
    }

    public void clear() {
        for (Rally rally : rallies.values()) if (rally.taskId >= 0) Bukkit.getScheduler().cancelTask(rally.taskId);
        rallies.clear();
    }

    private static final class Rally {
        private final Location location;
        private final long expiresAt;
        private final int taskId;
        private final String ownerName;
        private Rally(Location location, long expiresAt, int taskId, String ownerName) {
            this.location = location;
            this.expiresAt = expiresAt;
            this.taskId = taskId;
            this.ownerName = ownerName == null || ownerName.trim().isEmpty() ? "Unknown" : ownerName;
        }
    }
}
