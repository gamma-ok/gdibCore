package me.gdib.core.utilities.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.utilities.storage.PlaytimeRepository;
import me.gdib.core.utilities.storage.PlaytimeRepository.PlaytimeRecord;

/** Tracks persistent playtime independently of the Statistic module. */
public final class PlaytimeService {
    private final PlaytimeRepository repository;
    private final SchedulerManager scheduler;
    private final Map<UUID, PlaytimeRecord> records = new LinkedHashMap<>();
    private final Map<UUID, Long> sessionStartedAt = new HashMap<>();
    private final Map<UUID, Long> pendingSeconds = new HashMap<>();
    private final Map<UUID, String> pendingNames = new HashMap<>();
    private final CompletableFuture<Void> initialization = new CompletableFuture<>();
    private boolean ready;
    private boolean closed;

    public PlaytimeService(StorageManager storage, SchedulerManager scheduler) {
        this.repository = new PlaytimeRepository(storage);
        this.scheduler = scheduler;
    }

    public CompletableFuture<Void> initialize() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            sessionStartedAt.put(player.getUniqueId(), now);
            pendingNames.put(player.getUniqueId(), player.getName());
        }

        repository.migrateLegacy().thenCompose(migrated -> {
            if (migrated > 0) {
                Bukkit.getLogger().info("[Utilities] Migrated playtime records for " + migrated + " players.");
            }
            return repository.loadAll();
        }).whenComplete((loaded, error) -> scheduler.runSync(() -> {
            if (closed) {
                initialization.completeExceptionally(new IllegalStateException("Playtime service was closed."));
                return;
            }
            if (error != null) {
                initialization.completeExceptionally(error);
                return;
            }
            records.clear();
            records.putAll(loaded);
            for (Map.Entry<UUID, String> entry : pendingNames.entrySet()) {
                PlaytimeRecord record = records.computeIfAbsent(entry.getKey(),
                        id -> new PlaytimeRecord(id, entry.getValue(), 0L));
                record.setName(entry.getValue());
            }
            for (Map.Entry<UUID, Long> entry : pendingSeconds.entrySet()) {
                PlaytimeRecord record = records.computeIfAbsent(entry.getKey(),
                        id -> new PlaytimeRecord(id, pendingNames.get(entry.getKey()), 0L));
                record.addSeconds(entry.getValue());
                persist(record);
            }
            pendingSeconds.clear();
            pendingNames.clear();
            ready = true;
            initialization.complete(null);
        }));
        return initialization;
    }

    public CompletableFuture<Void> getInitializationFuture() {
        return initialization;
    }

    public boolean isReady() {
        return ready && !closed;
    }

    public void onJoin(Player player) {
        if (player == null || closed) return;
        sessionStartedAt.putIfAbsent(player.getUniqueId(), System.currentTimeMillis());
        pendingNames.put(player.getUniqueId(), player.getName());
        if (ready) {
            PlaytimeRecord record = records.computeIfAbsent(player.getUniqueId(),
                    id -> new PlaytimeRecord(id, player.getName(), 0L));
            record.setName(player.getName());
            pendingNames.remove(player.getUniqueId());
            persist(record);
        }
    }

    public void onQuit(Player player) {
        if (player == null || closed) return;
        UUID id = player.getUniqueId();
        Long started = sessionStartedAt.remove(id);
        if (started != null) {
            long elapsed = Math.max(0L, (System.currentTimeMillis() - started) / 1000L);
            if (ready) {
                PlaytimeRecord record = records.computeIfAbsent(id,
                        key -> new PlaytimeRecord(key, player.getName(), 0L));
                record.setName(player.getName());
                record.addSeconds(elapsed);
                persist(record);
            } else if (elapsed > 0L) {
                pendingSeconds.merge(id, elapsed, PlaytimeService::safeAdd);
                pendingNames.put(id, player.getName());
            }
        }
    }

    public long getSeconds(UUID id) {
        if (!isReady() || id == null) return 0L;
        PlaytimeRecord record = records.get(id);
        long total = record == null ? 0L : record.getSeconds();
        Long started = sessionStartedAt.get(id);
        if (started != null) total = safeAdd(total, Math.max(0L, (System.currentTimeMillis() - started) / 1000L));
        return total;
    }

    public String getFormattedPlaytime(UUID id) {
        return format(getSeconds(id));
    }

    public UUID findPlayerIdByName(String name) {
        if (!isReady() || name == null) return null;
        for (PlaytimeRecord record : records.values()) {
            if (record.getName().equalsIgnoreCase(name)) return record.getUniqueId();
        }
        return null;
    }

    public String getFormattedPlaytime(Player player) {
        return player == null ? "0s" : getFormattedPlaytime(player.getUniqueId());
    }

    public void saveSnapshots() {
        if (!isReady()) return;
        for (UUID id : new ArrayList<>(sessionStartedAt.keySet())) {
            Long started = sessionStartedAt.get(id);
            if (started == null) continue;
            long elapsed = Math.max(0L, (System.currentTimeMillis() - started) / 1000L);
            if (elapsed <= 0L) continue;
            PlaytimeRecord record = records.computeIfAbsent(id,
                    key -> new PlaytimeRecord(key, Bukkit.getOfflinePlayer(key).getName(), 0L));
            record.addSeconds(elapsed);
            persist(record);
            sessionStartedAt.put(id, started + elapsed * 1000L);
        }
    }

    private void persist(PlaytimeRecord record) {
        repository.save(record).exceptionally(error -> {
            Bukkit.getLogger().severe("[Utilities] Could not save playtime for " + record.getUniqueId()
                    + ": " + error.getMessage());
            return null;
        });
    }

    public void shutdown() {
        if (closed) return;
        if (ready) {
            saveSnapshots();
            for (PlaytimeRecord record : records.values()) persist(record);
        }
        closed = true;
        ready = false;
        sessionStartedAt.clear();
        pendingSeconds.clear();
        pendingNames.clear();
    }

    private static String format(long totalSeconds) {
        long remaining = Math.max(0L, totalSeconds);
        long days = remaining / 86400L;
        long hours = (remaining % 86400L) / 3600L;
        long minutes = (remaining % 3600L) / 60L;
        long seconds = remaining % 60L;
        if (days == 0L && hours == 0L && minutes == 0L) return seconds + "s";
        StringBuilder result = new StringBuilder();
        if (days > 0L) result.append(days).append("d ");
        if (hours > 0L || days > 0L) result.append(hours).append("h ");
        result.append(minutes).append("m ").append(seconds).append("s");
        return result.toString();
    }

    private static long safeAdd(long first, long second) {
        return Long.MAX_VALUE - first < second ? Long.MAX_VALUE : first + second;
    }
}
