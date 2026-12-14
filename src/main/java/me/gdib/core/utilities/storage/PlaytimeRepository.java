package me.gdib.core.utilities.storage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.common.storage.StorageManager;

/**
 * Stores accumulated playtime independently from PvP statistics.
 *
 * Legacy values are copied from stats:player:<uuid> into
 * playtime:player:<uuid>. Existing new-format records always win, preventing
 * duplicate migration if startup is interrupted and retried.
 */
public final class PlaytimeRepository {
    private static final String PREFIX = "playtime:player:";
    private static final String LEGACY_PREFIX = "stats:player:";

    private final StorageManager storage;

    public PlaytimeRepository(StorageManager storage) {
        if (storage == null) {
            throw new IllegalArgumentException("StorageManager cannot be null.");
        }
        this.storage = storage;
    }

    public CompletableFuture<Map<UUID, PlaytimeRecord>> loadAll() {
        return storage.loadAll(PREFIX).thenApply(rows -> {
            Map<UUID, PlaytimeRecord> result = new LinkedHashMap<>();
            for (Map.Entry<String, String> row : rows.entrySet()) {
                try {
                    UUID id = UUID.fromString(row.getKey().substring(PREFIX.length()));
                    YamlConfiguration yaml = new YamlConfiguration();
                    yaml.loadFromString(row.getValue());
                    result.put(id, new PlaytimeRecord(id, yaml.getString("name", "Unknown"),
                            Math.max(0L, yaml.getLong("seconds", 0L))));
                } catch (Exception ignored) {
                    // Ignore malformed records individually; other players remain loadable.
                }
            }
            return result;
        });
    }

    public CompletableFuture<Integer> migrateLegacy() {
        return storage.loadAll(PREFIX).thenCombine(storage.loadAll(LEGACY_PREFIX), (current, legacy) -> {
            Map<UUID, PlaytimeRecord> migrated = new LinkedHashMap<>();
            for (Map.Entry<String, String> row : legacy.entrySet()) {
                try {
                    UUID id = UUID.fromString(row.getKey().substring(LEGACY_PREFIX.length()));
                    if (current.containsKey(PREFIX + id.toString())) {
                        continue;
                    }
                    YamlConfiguration yaml = new YamlConfiguration();
                    yaml.loadFromString(row.getValue());
                    long seconds = Math.max(0L, yaml.getLong("playtime-seconds", 0L));
                    if (seconds <= 0L) {
                        continue;
                    }
                    migrated.put(id, new PlaytimeRecord(id, yaml.getString("name", "Unknown"), seconds));
                } catch (Exception ignored) {
                    // Preserve the original legacy record; malformed rows are not deleted.
                }
            }
            return migrated;
        }).thenCompose(migrated -> {
            CompletableFuture<?>[] saves = new CompletableFuture<?>[migrated.size()];
            AtomicInteger index = new AtomicInteger();
            for (PlaytimeRecord record : migrated.values()) {
                saves[index.getAndIncrement()] = save(record);
            }
            return CompletableFuture.allOf(saves).thenApply(ignored -> migrated.size());
        });
    }

    public CompletableFuture<Void> save(PlaytimeRecord record) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("name", record.getName());
        yaml.set("seconds", record.getSeconds());
        return storage.save(PREFIX + record.getUniqueId().toString(), yaml.saveToString());
    }

    public static final class PlaytimeRecord {
        private final UUID uniqueId;
        private String name;
        private long seconds;

        public PlaytimeRecord(UUID uniqueId, String name, long seconds) {
            this.uniqueId = uniqueId;
            this.name = name == null || name.isEmpty() ? "Unknown" : name;
            this.seconds = Math.max(0L, seconds);
        }

        public UUID getUniqueId() { return uniqueId; }
        public String getName() { return name; }
        public long getSeconds() { return seconds; }
        public void setName(String name) {
            if (name != null && !name.isEmpty()) this.name = name;
        }
        public void addSeconds(long amount) {
            if (amount > 0L) seconds = Long.MAX_VALUE - seconds < amount ? Long.MAX_VALUE : seconds + amount;
        }
    }
}
