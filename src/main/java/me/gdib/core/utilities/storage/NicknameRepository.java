package me.gdib.core.utilities.storage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.common.storage.StorageManager;

/** Persists custom player nicknames by UUID. */
public final class NicknameRepository {
    private static final String PREFIX = "nickname:player:";
    private final StorageManager storage;

    public NicknameRepository(StorageManager storage) {
        if (storage == null) throw new IllegalArgumentException("StorageManager cannot be null.");
        this.storage = storage;
    }

    public CompletableFuture<Map<UUID, NicknameRecord>> loadAll() {
        return storage.loadAll(PREFIX).thenApply(rows -> {
            Map<UUID, NicknameRecord> result = new LinkedHashMap<>();
            for (Map.Entry<String, String> row : rows.entrySet()) {
                try {
                    UUID id = UUID.fromString(row.getKey().substring(PREFIX.length()));
                    YamlConfiguration yaml = new YamlConfiguration();
                    yaml.loadFromString(row.getValue());
                    String nickname = yaml.getString("nickname");
                    if (nickname != null && !nickname.isEmpty()) {
                        result.put(id, new NicknameRecord(id, yaml.getString("name", "Unknown"), nickname));
                    }
                } catch (Exception ignored) {
                    // Ignore malformed records individually.
                }
            }
            return result;
        });
    }

    public CompletableFuture<Void> save(NicknameRecord record) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("name", record.getName());
        yaml.set("nickname", record.getNickname());
        return storage.save(PREFIX + record.getUniqueId(), yaml.saveToString());
    }

    public CompletableFuture<Void> delete(UUID id) {
        return storage.delete(PREFIX + id);
    }

    public static final class NicknameRecord {
        private final UUID uniqueId;
        private String name;
        private final String nickname;

        public NicknameRecord(UUID uniqueId, String name, String nickname) {
            this.uniqueId = uniqueId;
            this.name = name == null || name.isEmpty() ? "Unknown" : name;
            this.nickname = nickname;
        }

        public UUID getUniqueId() { return uniqueId; }
        public String getName() { return name; }
        public String getNickname() { return nickname; }
        public void setName(String name) {
            if (name != null && !name.isEmpty()) this.name = name;
        }
    }
}
