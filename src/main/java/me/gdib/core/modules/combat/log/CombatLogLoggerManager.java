package me.gdib.core.modules.combat.log;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import me.gdib.core.kernel.ModuleContext;

/** Owns combat-logger entity lookup and its scheduled lifecycle tasks. */
final class CombatLogLoggerManager {
    private static final long MONITOR_INTERVAL_TICKS = 20L;

    private final ModuleContext context;
    private final Map<UUID, CombatLogRecord> pending;
    private final Map<UUID, Integer> expiryTasks = new HashMap<>();
    private int monitorTaskId = -1;

    CombatLogLoggerManager(ModuleContext context, Map<UUID, CombatLogRecord> pending) {
        if (context == null || pending == null)
            throw new IllegalArgumentException("Combat logger manager dependencies are required");
        this.context = context;
        this.pending = pending;
    }

    void startMonitoring(Runnable monitorTask) {
        if (monitorTask == null)
            throw new IllegalArgumentException("Monitor task cannot be null");
        if (monitorTaskId >= 0)
            context.cancelTask(monitorTaskId);
        monitorTaskId = context.runTimer(monitorTask, MONITOR_INTERVAL_TICKS, MONITOR_INTERVAL_TICKS);
    }

    Entity findLogger(CombatLogRecord record, boolean forceChunkLoad) {
        if (record == null || record.zombieId == null)
            return null;
        World world = Bukkit.getWorld(record.worldName);
        if (world == null)
            return null;
        if (forceChunkLoad && record.lastLocation != null)
            world.getChunkAt(record.lastLocation);
        for (Entity entity : world.getEntities()) {
            if (record.zombieId.equals(entity.getUniqueId()))
                return entity;
        }
        return null;
    }

    CombatLogRecord findRecord(UUID zombieId) {
        if (zombieId == null)
            return null;
        for (CombatLogRecord record : pending.values()) {
            if (zombieId.equals(record.zombieId))
                return record;
        }
        return null;
    }

    void scheduleExpiry(CombatLogRecord record, Runnable onExpiry) {
        if (record == null || onExpiry == null)
            return;
        cancelExpiry(record.playerId);
        long remaining = Math.max(1L, record.expiresAt - System.currentTimeMillis());
        int taskId = context.runLater(() -> {
            CombatLogRecord current = pending.get(record.playerId);
            if (current == null || current.zombieId == null || !current.zombieId.equals(record.zombieId))
                return;
            expiryTasks.remove(record.playerId);
            onExpiry.run();
        }, Math.max(1L, remaining / 50L));
        expiryTasks.put(record.playerId, taskId);
    }

    void cancelExpiry(UUID playerId) {
        Integer taskId = expiryTasks.remove(playerId);
        if (taskId != null)
            context.cancelTask(taskId);
    }

    void shutdown() {
        if (monitorTaskId >= 0) {
            context.cancelTask(monitorTaskId);
            monitorTaskId = -1;
        }
        for (Integer taskId : expiryTasks.values())
            context.cancelTask(taskId);
        expiryTasks.clear();
    }
}
