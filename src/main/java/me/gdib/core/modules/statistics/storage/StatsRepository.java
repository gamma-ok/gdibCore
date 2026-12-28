package me.gdib.core.modules.statistics.storage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.common.progression.LevelProgression;
import me.gdib.core.modules.statistics.config.LevelsConfig;

/**
 * Persists one compact YAML record per UUID through gdibCore's shared storage
 * provider.
 */
public final class StatsRepository {
	private static final String PREFIX = "stats:player:";
	private final StorageManager storage;
	private final Logger logger;
	private final long baseXp;
	private final long increasePerLevel;

	public StatsRepository(StorageManager storage, Logger logger, LevelsConfig levels) {
		this.storage = storage;
		this.logger = logger;
		this.baseXp = levels.getBaseXp();
		this.increasePerLevel = levels.getIncreasePerLevel();
	}

	public CompletableFuture<Map<UUID, PlayerStats>> loadAll() {
		return storage.loadAll(PREFIX).thenCompose(rows -> {
			Map<UUID, PlayerStats> result = new LinkedHashMap<>();
			java.util.List<CompletableFuture<Void>> migrations = new java.util.ArrayList<>();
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
					stats.setStat("koth-captures", yaml.getLong("koth-captures", 0L));
					boolean legacyProgression = !yaml.contains("progression.level");
					if (!legacyProgression) {
						stats.setProgression(Math.max(1, yaml.getInt("progression.level", 1)),
								Math.max(0L, yaml.getLong("progression.level-xp", 0L)));
					} else {
						long legacyXp = Math.max(0L, yaml.getLong("xp", 0L));
						long low = 1L, high = Integer.MAX_VALUE;
						while (low < high) {
							long mid = low + (high - low + 1L) / 2L;
							if (LevelProgression.requiredToReachLevel(mid, baseXp, increasePerLevel) <= legacyXp)
								low = mid;
							else high = mid - 1L;
						}
						long intoLevel = legacyXp - LevelProgression.requiredToReachLevel(low, baseXp, increasePerLevel);
						stats.setProgression((int) low, intoLevel);
					}
					result.put(id, stats);
					if (legacyProgression) migrations.add(save(stats).exceptionally(error -> {
						logger.warning("[Statistic] Could not migrate player progression for " + id + ": " + error.getMessage());
						return null;
					}));
				} catch (Exception exception) {
					logger.warning("[Statistic] Skipping malformed player record '" + row.getKey() + "': "
							+ exception.getMessage());
				}
			}
			return CompletableFuture.allOf(migrations.toArray(new CompletableFuture<?>[0])).thenApply(ignored -> result);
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
		yaml.set("koth-captures", stats.getKothCaptures());
		yaml.set("progression.level", stats.getLevel());
		yaml.set("progression.level-xp", stats.getLevelXp());
		return storage.save(PREFIX + stats.getUniqueId().toString(), yaml.saveToString());
	}
}
