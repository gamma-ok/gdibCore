package me.gdib.core.modules.milestones.storage;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.modules.milestones.model.MilestoneRecord;
import me.gdib.core.modules.milestones.model.MilestoneScope;

/** Stores milestone snapshots in gdibCore's shared key/value storage. */
public final class MilestonesRepository {
    private static final String PLAYER_PREFIX = "milestones:player:";
    private static final String CLAN_PREFIX = "milestones:clan:";
    private final StorageManager storage;
    private final Logger logger;

    public MilestonesRepository(StorageManager storage, Logger logger) { this.storage = storage; this.logger = logger; }

    public CompletableFuture<Map<String, MilestoneRecord>> loadAll() {
        CompletableFuture<Map<String, String>> players = storage.loadAll(PLAYER_PREFIX);
        CompletableFuture<Map<String, String>> clans = storage.loadAll(CLAN_PREFIX);
        return players.thenCombine(clans, (p, c) -> {
            Map<String, MilestoneRecord> result = new LinkedHashMap<>();
            readRows(result, p, MilestoneScope.PLAYER, PLAYER_PREFIX);
            readRows(result, c, MilestoneScope.CLAN, CLAN_PREFIX);
            return result;
        });
    }

    private void readRows(Map<String, MilestoneRecord> output, Map<String, String> rows, MilestoneScope scope, String prefix) {
        for (Map.Entry<String, String> row : rows.entrySet()) {
            try {
                String[] parts = row.getKey().substring(prefix.length()).split(":", 2);
                if (parts.length != 2) throw new IllegalArgumentException("Invalid record key");
                UUID owner = UUID.fromString(parts[0]);
                String category = parts[1];
                YamlConfiguration yaml = new YamlConfiguration(); yaml.loadFromString(row.getValue());
                MilestoneRecord record = new MilestoneRecord(scope, owner, category);
                record.restore(yaml.getLong("progress"), yaml.getLong("source-value", yaml.getLong("progress")),
                        yaml.getLong("source-baseline", 0L), integerSet(yaml.getIntegerList("unlocked")),
                        integerSet(yaml.getIntegerList("claimed")), uuidMap(yaml, "eligible"),
                        uuidMap(yaml, "revoked"), uuidMap(yaml, "member-claims"));
                output.put(key(scope, owner, category), record);
            } catch (Exception ex) {
                logger.warning("[Milestones] Skipping malformed record '" + row.getKey() + "': " + ex.getMessage());
            }
        }
    }

    public CompletableFuture<Void> save(MilestoneRecord record) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("progress", record.getProgress());
        yaml.set("source-value", record.getSourceValue());
        yaml.set("source-baseline", record.getSourceBaseline());
        yaml.set("unlocked", new java.util.ArrayList<>(record.getUnlocked()));
        yaml.set("claimed", new java.util.ArrayList<>(record.getClaimed()));
        writeUuidMap(yaml, "eligible", record.eligibleSnapshot());
        writeUuidMap(yaml, "revoked", record.revokedSnapshot());
        writeUuidMap(yaml, "member-claims", record.claimsSnapshot());
        return storage.save(storageKey(record), yaml.saveToString());
    }

    public CompletableFuture<Void> delete(MilestoneRecord record) { return storage.delete(storageKey(record)); }
    public static String key(MilestoneScope scope, UUID owner, String category) { return scope.name().toLowerCase() + ":" + owner + ":" + category; }
    private String storageKey(MilestoneRecord record) { return (record.getScope() == MilestoneScope.PLAYER ? PLAYER_PREFIX : CLAN_PREFIX) + record.getOwnerId() + ":" + record.getCategory(); }
    private static Set<Integer> integerSet(java.util.List<Integer> values) { return new LinkedHashSet<>(values); }
    private static Map<Integer, Set<UUID>> uuidMap(YamlConfiguration yaml, String path) {
        Map<Integer, Set<UUID>> result = new LinkedHashMap<>();
        if (!yaml.isConfigurationSection(path)) return result;
        for (String id : yaml.getConfigurationSection(path).getKeys(false)) {
            Set<UUID> values = new LinkedHashSet<>();
            for (String value : yaml.getStringList(path + "." + id)) try { values.add(UUID.fromString(value)); } catch (IllegalArgumentException ignored) { }
            try { result.put(Integer.parseInt(id), values); } catch (NumberFormatException ignored) { }
        }
        return result;
    }
    private static void writeUuidMap(YamlConfiguration yaml, String path, Map<Integer, Set<UUID>> values) {
        values.forEach((id, members) -> yaml.set(path + "." + id, members.stream().map(UUID::toString).collect(java.util.stream.Collectors.toList())));
    }
}
