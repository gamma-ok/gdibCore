package me.gdib.core.modules.statistics.storage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.modules.statistics.model.PlayerStats;

/**
 * Persists one compact YAML record per UUID through gdibCore's shared storage
 * provider.
 */
public final class StatsRepository {
	private static final String PREFIX = "stats:player:";
	private final StorageManager storage;
	private final Logger logger;

	public StatsRepository(StorageManager storage, Logger logger) {
		this.storage = storage;
		this.logger = logger;
	}

	public CompletableFuture<Map<UUID, PlayerStats>> loadAll() {
		return storage.loadAll(PREFIX).thenApply(rows -> {
			Map<UUID, PlayerStats> result = new LinkedHashMap<>();
			for (Map.Entry<String, String> row : rows.entrySet()) {
				try {
					String rawId = row.getKey().substring(PREFIX.length());
					UUID id = UUID.fromString(rawId);
					YamlConfiguration yaml = new YamlConfiguration();
					yaml.loadFromString(row.getValue());
					PlayerStats stats = new PlayerStats(id, yaml.getString("name", "Unknown"));
					stats.setStat("kills", yaml.getLong("kills"));
					stats.setStat("deaths", yaml.getLong("deaths"));
					stats.setStat("assists", yaml.getLong("assists"));
					stats.setStat("killstreak", yaml.getLong("killstreak"));
					stats.setStat("best-killstreak", yaml.getLong("best-killstreak"));
					stats.setStat("xp", yaml.getLong("xp"));
					result.put(id, stats);
				} catch (Exception exception) {
					// A malformed individual record must not prevent other players from loading.
					logger.warning("[Statistic] Skipping malformed player record '" + row.getKey() + "': "
							+ exception.getMessage());
				}
			}
			return result;
		});
	}

	public CompletableFuture<Void> save(PlayerStats stats) {
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.set("name", stats.getName());
		yaml.set("kills", stats.getKills());
		yaml.set("deaths", stats.getDeaths());
		yaml.set("assists", stats.getAssists());
		yaml.set("killstreak", stats.getKillstreak());
		yaml.set("best-killstreak", stats.getBestKillstreak());
		yaml.set("xp", stats.getXp());
		return storage.save(PREFIX + stats.getUniqueId().toString(), yaml.saveToString());
	}
}
