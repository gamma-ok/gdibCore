package me.gdib.core.modules.statistics.service;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.statistics.config.LevelsConfig;
import me.gdib.core.modules.statistics.config.StatsConfig;
import me.gdib.core.modules.statistics.model.LevelProgress;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.modules.statistics.storage.StatsRepository;

/**
 * Owns in-memory PvP statistics, progression, and leaderboard snapshots.
 * Main-thread mutations only.
 */
public final class StatsService {
	private final StatsRepository repository;
	private final StatsConfig config;
	private final LevelsConfig levels;
	private final MessageManager messages;
	private final Map<UUID, PlayerStats> records = new LinkedHashMap<>();
	private final Map<UUID, Map<UUID, DamageContribution>> contributions = new HashMap<>();
	private final Map<String, Long> arrowCooldowns = new HashMap<>();
	private final Map<UUID, String> pendingNames = new HashMap<>();
	private final Map<UUID, Long> playtimeSessionStartedAt = new HashMap<>();
	private final Map<String, List<PlayerStats>> leaderboardCache = new HashMap<>();
	private boolean leaderboardCacheDirty = true;
	private volatile boolean ready;
	private boolean closed;

	public StatsService(StatsRepository repository, StatsConfig config, LevelsConfig levels, MessageManager messages) {
		this.repository = repository;
		this.config = config;
		this.levels = levels;
		this.messages = messages;
	}

	public CompletableFuture<Map<UUID, PlayerStats>> load() {
		return repository.loadAll();
	}

	/** Applies the asynchronously loaded records on Bukkit's main thread. */
	public void completeLoad(Map<UUID, PlayerStats> loaded) {
		if (closed)
			return;
		records.clear();
		records.putAll(loaded);
		invalidateLeaderboards();
		ready = true;
		for (Map.Entry<UUID, String> pending : pendingNames.entrySet()) {
			PlayerStats stats = records.computeIfAbsent(pending.getKey(),
					id -> new PlayerStats(id, pending.getValue()));
			stats.setName(pending.getValue());
			persist(stats);
		}
		pendingNames.clear();
		for (Player player : Bukkit.getOnlinePlayers()) {
			PlayerStats stats = getOrCreate(player.getUniqueId(), player.getName());
			stats.setName(player.getName());
			playtimeSessionStartedAt.putIfAbsent(player.getUniqueId(), System.currentTimeMillis());
			persist(stats);
		}
	}

	public boolean isReady() {
		return ready && !closed;
	}

	public void onJoin(Player player) {
		if (closed)
			return;
		if (!ready) {
			pendingNames.put(player.getUniqueId(), player.getName());
			playtimeSessionStartedAt.putIfAbsent(player.getUniqueId(), System.currentTimeMillis());
			return;
		}
		PlayerStats stats = getOrCreate(player.getUniqueId(), player.getName());
		stats.setName(player.getName());
		playtimeSessionStartedAt.putIfAbsent(player.getUniqueId(), System.currentTimeMillis());
		persist(stats);
	}

	public void onQuit(Player player) {
		if (player == null || closed)
			return;
		PlayerStats stats = records.get(player.getUniqueId());
		if (stats != null) {
			flushPlaytime(player.getUniqueId(), true);
			persist(stats);
		} else {
			playtimeSessionStartedAt.remove(player.getUniqueId());
		}
		contributions.remove(player.getUniqueId());
		for (Map<UUID, DamageContribution> byAttacker : contributions.values()) {
			byAttacker.remove(player.getUniqueId());
		}
		contributions.entrySet().removeIf(entry -> entry.getValue().isEmpty());
		String id = player.getUniqueId().toString();
		arrowCooldowns.keySet().removeIf(key -> key.startsWith(id + ":") || key.endsWith(":" + id));
	}

	public void recordDamage(Player attacker, Player victim, double damage) {
		if (!isReady() || attacker == null || victim == null || damage <= 0
				|| attacker.getUniqueId().equals(victim.getUniqueId()))
			return;
		PlayerStats attackerStats = getOrCreate(attacker.getUniqueId(), attacker.getName());
		attackerStats.setName(attacker.getName());
		PlayerStats victimStats = getOrCreate(victim.getUniqueId(), victim.getName());
		victimStats.setName(victim.getName());
		long now = System.currentTimeMillis();
		long cutoff = now - config.getAssistWindowSeconds() * 1000L;
		Map<UUID, DamageContribution> byAttacker = contributions.computeIfAbsent(victim.getUniqueId(),
				id -> new HashMap<>());
		byAttacker.entrySet().removeIf(entry -> entry.getValue().lastDamageAt < cutoff);
		DamageContribution contribution = byAttacker.computeIfAbsent(attacker.getUniqueId(),
				id -> new DamageContribution());
		contribution.damage += damage;
		contribution.lastDamageAt = now;
		contribution.name = attacker.getName();
	}

	public void recordArrowHit(Player attacker, Player victim, double damage) {
		if (!isReady() || !config.isArrowXpEnabled() || attacker == null || victim == null || damage <= 0
				|| attacker.getUniqueId().equals(victim.getUniqueId()))
			return;
		if (config.isArrowCooldownEnabled() && config.getArrowCooldownSeconds() > 0) {
			String key = attacker.getUniqueId() + ":" + victim.getUniqueId();
			long now = System.nanoTime();
			long cooldown = config.getArrowCooldownSeconds() * 1_000_000_000L;
			Long previous = arrowCooldowns.get(key);
			if (previous != null && now - previous < cooldown)
				return;
			arrowCooldowns.put(key, now);
			if (arrowCooldowns.size() > 4096)
				arrowCooldowns.entrySet().removeIf(e -> now - e.getValue() >= cooldown);
		}
		awardXp(attacker, config.getArrowAmount());
	}

	public void recordDeath(Player victim, Player killer) {
		if (!isReady() || victim == null)
			return;
		PlayerStats victimStats = getOrCreate(victim.getUniqueId(), victim.getName());
		victimStats.setName(victim.getName());
		if (config.isDeathsEnabled())
			victimStats.addDeath();

		long lostStreak = victimStats.resetKillstreak();
		if (lostStreak >= config.getMinimumStreak() && config.isKillstreakEnabled()
				&& config.isLostBroadcastEnabled()) {
			String killerName = killer == null || killer.getUniqueId().equals(victim.getUniqueId()) ? "the environment"
					: killer.getName();
			broadcast("statistic.killstreak-lost",
					values("victim", victim.getName(), "streak", String.valueOf(lostStreak), "killer", killerName));
		}
		persist(victimStats);

		if (killer != null && killer.isOnline() && !killer.getUniqueId().equals(victim.getUniqueId())) {
			PlayerStats killerStats = getOrCreate(killer.getUniqueId(), killer.getName());
			killerStats.setName(killer.getName());
			if (config.isKillsEnabled())
				killerStats.addKill();
			killerStats.incrementKillstreak(config.isBestKillstreakEnabled());
			long streak = killerStats.getKillstreak();
			if (config.isKillstreakEnabled() && config.isKillstreakBroadcastEnabled()
					&& streak >= config.getMinimumStreak()
					&& (streak - config.getMinimumStreak()) % config.getBroadcastInterval() == 0) {
				broadcast("statistic.killstreak", values("player", killer.getName(), "streak", String.valueOf(streak)));
			}
			if (config.isKillXpEnabled())
				awardXp(killer, calculateKillXp(killerStats, victimStats));
			persist(killerStats);

			awardAssists(victim, killer);
		}
		contributions.remove(victim.getUniqueId());
	}

	private void awardAssists(Player victim, Player killer) {
		if (!config.isAssistsEnabled() && !config.isAssistXpEnabled())
			return;
		Map<UUID, DamageContribution> attackers = contributions.get(victim.getUniqueId());
		if (attackers == null)
			return;
		long cutoff = System.currentTimeMillis() - config.getAssistWindowSeconds() * 1000L;
		for (Map.Entry<UUID, DamageContribution> entry : attackers.entrySet()) {
			UUID attackerId = entry.getKey();
			DamageContribution contribution = entry.getValue();
			if (attackerId.equals(killer.getUniqueId()) || attackerId.equals(victim.getUniqueId())
					|| contribution.lastDamageAt < cutoff || contribution.damage <= 0)
				continue;
			PlayerStats assister = records.get(attackerId);
			if (assister == null)
				assister = getOrCreate(attackerId, contribution.name);
			assister.setName(contribution.name);
			if (config.isAssistsEnabled())
				assister.addAssist();
			if (config.isAssistXpEnabled())
				awardXp(attackerId, config.getAssistAmount());
			persist(assister);
		}
	}

	private long calculateKillXp(PlayerStats killer, PlayerStats victim) {
		long bonus = 0;
		if (config.isKillLevelModifierEnabled()) {
			int killerLevel = getLevel(killer).getLevel();
			int victimLevel = getLevel(victim).getLevel();
			long difference = Math.max(0, victimLevel - killerLevel);
			try {
				bonus = Math.min(config.getMaxBonus(), Math.multiplyExact(difference, config.getPerLevelDifference()));
			} catch (ArithmeticException ignored) {
				bonus = config.getMaxBonus();
			}
		}
		return safeAdd(config.getBaseKillXp(), bonus);
	}

	public void awardXp(Player player, long amount) {
		if (player == null)
			return;
		awardXp(player.getUniqueId(), amount);
	}

	private void awardXp(UUID id, long amount) {
		if (amount <= 0 || !isReady())
			return;
		PlayerStats stats = getOrCreate(id, id.toString());
		int oldLevel = getLevel(stats).getLevel();
		stats.addXp(amount);
		int newLevel = getLevel(stats).getLevel();
		persist(stats);
		if (newLevel > oldLevel) {
			Player online = Bukkit.getPlayer(id);
			if (online != null && online.isOnline()) {
				sendList(online, "statistic.level-up", values("level", String.valueOf(newLevel), "next_level",
						String.valueOf(newLevel + 1), "xp_to_next", String.valueOf(getLevel(stats).getXpToNext())));
			}
		}
	}

	public PlayerStats getOrCreate(UUID id, String name) {
		PlayerStats stats = records.get(id);
		if (stats == null) {
			stats = new PlayerStats(id, name);
			records.put(id, stats);
		} else if (name != null && !name.isEmpty())
			stats.setName(name);
		return stats;
	}

	public PlayerStats get(UUID id) {
		return records.get(id);
	}

	public PlayerStats findByName(String name) {
		if (name == null)
			return null;
		for (PlayerStats stats : records.values())
			if (stats.getName().equalsIgnoreCase(name))
				return stats;
		return null;
	}

	public List<PlayerStats> getAll() {
		return Collections.unmodifiableList(new ArrayList<>(records.values()));
	}

	public LevelProgress getLevel(PlayerStats stats) {
		return new LevelProgress(stats.getXp(), levels);
	}

	public String getPlaceholder(Player player, String key) {
		if (!isReady())
			return "0";
		PlayerStats stats = player == null ? null : getOrCreate(player.getUniqueId(), player.getName());
		if (stats == null)
			return "0";
		return getPlaceholder(stats, key);
	}

	public String getPlaceholder(PlayerStats stats, String key) {
		LevelProgress progress = getLevel(stats);
		switch (key) {
		case "kills":
			return config.isKillsEnabled() ? String.valueOf(stats.getKills()) : "0";
		case "deaths":
			return config.isDeathsEnabled() ? String.valueOf(stats.getDeaths()) : "0";
		case "assists":
			return config.isAssistsEnabled() ? String.valueOf(stats.getAssists()) : "0";
		case "killstreak":
			return config.isKillstreakEnabled() ? String.valueOf(stats.getKillstreak()) : "0";
		case "best_killstreak":
			return config.isBestKillstreakEnabled() ? String.valueOf(stats.getBestKillstreak()) : "0";
		case "kdr":
			return config.isKillsEnabled() && config.isDeathsEnabled() ? formatKdr(stats) : "0";
		case "level":
			return String.valueOf(progress.getLevel());
		case "next_level":
			return String.valueOf(progress.getLevel() + 1);
		case "level_progress":
			return String.valueOf(progress.getPercentage());
		case "level_progress_bar":
			return progress.getProgressBar();
		case "xp":
			return String.valueOf(stats.getXp());
		case "level_xp":
			return String.valueOf(progress.getXpIntoLevel());
		case "level_xp_required":
			return String.valueOf(progress.getXpForNext());
		case "xp_to_next":
			return String.valueOf(progress.getXpToNext());
		case "level_tag":
			return progress.getLevelTag();
		case "playtime":
			return formatPlaytime(getCurrentPlaytimeSeconds(stats));
		default:
			return "0";
		}
	}

	public String getPlaceholder(UUID playerId, String key) {
		if (!isReady() || playerId == null)
			return "0";
		PlayerStats stats = records.get(playerId);
		if (stats == null)
			return "0";
		return getPlaceholder(stats, key);
	}

	public long getCurrentPlaytimeSeconds(PlayerStats stats) {
		long total = stats.getPlaytimeSeconds();
		Long startedAt = playtimeSessionStartedAt.get(stats.getUniqueId());
		if (startedAt != null) {
			long elapsed = Math.max(0L, (System.currentTimeMillis() - startedAt) / 1000L);
			total = safeAdd(total, elapsed);
		}
		return total;
	}

	/** Checkpoints active sessions every minute while preserving sub-second remainder. */
	public void savePlaytimeSnapshots() {
		if (!isReady())
			return;
		for (UUID id : new ArrayList<>(playtimeSessionStartedAt.keySet()))
			flushPlaytime(id, false);
	}

	private void flushPlaytime(UUID id, boolean endSession) {
		Long startedAt = playtimeSessionStartedAt.get(id);
		if (startedAt == null)
			return;
		long now = System.currentTimeMillis();
		long elapsedSeconds = Math.max(0L, (now - startedAt) / 1000L);
		PlayerStats stats = records.get(id);
		if (stats != null && elapsedSeconds > 0L) {
			stats.addPlaytimeSeconds(elapsedSeconds);
			persist(stats);
		}
		if (endSession) {
			playtimeSessionStartedAt.remove(id);
		} else {
			playtimeSessionStartedAt.put(id, startedAt + elapsedSeconds * 1000L);
		}
	}

	private String formatPlaytime(long totalSeconds) {
		long remainingSeconds = Math.max(0L, totalSeconds);
		long days = remainingSeconds / 86400L;
		long hours = (remainingSeconds % 86400L) / 3600L;
		long minutes = (remainingSeconds % 3600L) / 60L;
		long seconds = remainingSeconds % 60L;
		if (days == 0 && hours == 0 && minutes == 0)
			return seconds + "s";
		StringBuilder result = new StringBuilder();
		if (days > 0)
			result.append(days).append("d ");
		if (hours > 0 || days > 0)
			result.append(hours).append("h ");
		result.append(minutes).append("m ").append(seconds).append("s");
		return result.toString();
	}

	public String formatKdr(PlayerStats stats) {
		if (stats.getDeaths() == 0)
			return String.valueOf(stats.getKills());
		double value = (double) stats.getKills() / (double) stats.getDeaths();
		DecimalFormat format = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.US));
		return format.format(value);
	}

	public List<PlayerStats> getLeaderboard(String type) {
		if (!isLeaderboardTypeEnabled(type))
			return Collections.emptyList();
		if (leaderboardCacheDirty)
			rebuildLeaderboardCache();
		return leaderboardCache.getOrDefault(type, Collections.emptyList());
	}

	private void rebuildLeaderboardCache() {
		leaderboardCache.clear();
		for (String type : new String[] { "kills", "deaths", "assists", "kdr", "killstreak", "best-killstreak", "level",
				"xp" }) {
			List<PlayerStats> result = new ArrayList<>();
			for (PlayerStats stats : records.values()) {
				if (leaderboardScore(stats, type) > 0.0D)
					result.add(stats);
			}

			Comparator<PlayerStats> comparator;
			switch (type) {
			case "kills":
				comparator = Comparator.comparingLong(PlayerStats::getKills).reversed()
						.thenComparing(Comparator.comparingLong(PlayerStats::getXp).reversed());
				break;
			case "deaths":
				comparator = Comparator.comparingLong(PlayerStats::getDeaths).reversed()
						.thenComparing(Comparator.comparingLong(PlayerStats::getXp).reversed());
				break;
			case "assists":
				comparator = Comparator.comparingLong(PlayerStats::getAssists).reversed()
						.thenComparing(Comparator.comparingLong(PlayerStats::getXp).reversed());
				break;
			case "kdr":
				comparator = Comparator.comparingDouble(this::kdrValue).reversed()
						.thenComparing(Comparator.comparingLong(PlayerStats::getKills).reversed());
				break;
			case "killstreak":
				comparator = Comparator.comparingLong(PlayerStats::getKillstreak).reversed()
						.thenComparing(Comparator.comparingLong(PlayerStats::getBestKillstreak).reversed());
				break;
			case "best-killstreak":
				comparator = Comparator.comparingLong(PlayerStats::getBestKillstreak).reversed()
						.thenComparing(Comparator.comparingLong(PlayerStats::getKills).reversed());
				break;
			case "level":
			case "xp":
				comparator = Comparator.comparingLong(PlayerStats::getXp).reversed();
				break;
			default:
				continue;
			}

			comparator = comparator.thenComparing(PlayerStats::getName, String.CASE_INSENSITIVE_ORDER);
			result.sort(comparator);
			if (result.size() > 10)
				result = new ArrayList<>(result.subList(0, 10));
			leaderboardCache.put(type, Collections.unmodifiableList(result));
		}
		leaderboardCacheDirty = false;
	}

	private double leaderboardScore(PlayerStats stats, String type) {
		switch (type) {
		case "kills":
			return config.isKillsEnabled() ? stats.getKills() : 0;
		case "deaths":
			return config.isDeathsEnabled() ? stats.getDeaths() : 0;
		case "assists":
			return config.isAssistsEnabled() ? stats.getAssists() : 0;
		case "kdr":
			return config.isKillsEnabled() && config.isDeathsEnabled() ? kdrValue(stats) : 0;
		case "killstreak":
			return config.isKillstreakEnabled() ? stats.getKillstreak() : 0;
		case "best-killstreak":
			return config.isBestKillstreakEnabled() ? stats.getBestKillstreak() : 0;
		case "level":
		case "xp":
			return stats.getXp();
		default:
			return 0;
		}
	}

	public boolean isLeaderboardTypeEnabled(String type) {
		switch (type) {
		case "kills":
			return config.isKillsEnabled();
		case "deaths":
			return config.isDeathsEnabled();
		case "assists":
			return config.isAssistsEnabled();
		case "kdr":
			return config.isKillsEnabled() && config.isDeathsEnabled();
		case "killstreak":
			return config.isKillstreakEnabled();
		case "best-killstreak":
			return config.isBestKillstreakEnabled();
		case "level":
		case "xp":
			return true;
		default:
			return false;
		}
	}

	public String getLeaderboardPlaceholder(String type, int position, String field) {
		if (!isReady() || !config.isLeaderboardEnabled() || position < 1 || position > 10
				|| !isLeaderboardTypeEnabled(type)) {
			return "name".equals(field) ? "---" : "0";
		}
		List<PlayerStats> top = getLeaderboard(type);
		if (position > top.size())
			return "name".equals(field) ? "---" : "0";
		PlayerStats record = top.get(position - 1);
		if ("name".equals(field))
			return record.getName();
		if ("value".equals(field))
			return leaderboardValue(record, type);
		return "0";
	}

	private void invalidateLeaderboards() {
		leaderboardCacheDirty = true;
	}

	public String leaderboardValue(PlayerStats stats, String type) {
		switch (type) {
		case "kills":
			return String.valueOf(stats.getKills());
		case "deaths":
			return String.valueOf(stats.getDeaths());
		case "assists":
			return String.valueOf(stats.getAssists());
		case "kdr":
			return config.isKillsEnabled() && config.isDeathsEnabled() ? formatKdr(stats) : "0";
		case "killstreak":
			return String.valueOf(stats.getKillstreak());
		case "best-killstreak":
			return String.valueOf(stats.getBestKillstreak());
		case "level":
			return String.valueOf(getLevel(stats).getLevel());
		case "xp":
			return String.valueOf(stats.getXp());
		default:
			return "0";
		}
	}

	public void setStat(PlayerStats stats, String stat, long value) {
		stats.setStat(stat, value);
		persist(stats);
	}

	public void addStat(PlayerStats stats, String stat, long amount) {
		long current = stats.getStat(stat);
		long next;
		if (amount > 0 && Long.MAX_VALUE - current < amount)
			next = Long.MAX_VALUE;
		else if (amount < 0 && current < -amount)
			next = 0;
		else
			next = Math.max(0, current + amount);
		stats.setStat(stat, next);
		persist(stats);
	}

	public void setLevel(PlayerStats stats, long level) {
		long boundedLevel = Math.max(1L, Math.min((long) Integer.MAX_VALUE, level));
		stats.setStat("xp", LevelProgress.requiredForLevel(boundedLevel, levels));
		persist(stats);
	}

	public void addLevels(PlayerStats stats, long amount) {
		long currentLevel = getLevel(stats).getLevel();
		long nextLevel;
		if (amount > 0 && Long.MAX_VALUE - currentLevel < amount)
			nextLevel = Integer.MAX_VALUE;
		else if (amount < 0 && currentLevel < 1L - amount)
			nextLevel = 1;
		else
			nextLevel = Math.max(1L, Math.min((long) Integer.MAX_VALUE, currentLevel + amount));
		setLevel(stats, nextLevel);
	}

	public void reset(PlayerStats stats, String stat) {
		if ("level".equals(stat))
			setLevel(stats, 1);
		else {
			stats.setStat(stat, 0);
			persist(stats);
		}
	}

	public void resetAll(PlayerStats stats) {
		stats.resetAll();
		persist(stats);
	}

	private double kdrValue(PlayerStats stats) {
		return stats.getDeaths() == 0 ? stats.getKills() : (double) stats.getKills() / stats.getDeaths();
	}

	private void persist(PlayerStats stats) {
		if (closed)
			return;
		invalidateLeaderboards();
		repository.save(stats).exceptionally(error -> {
			Bukkit.getLogger()
					.severe("Could not save Stats record for " + stats.getUniqueId() + ": " + error.getMessage());
			return null;
		});
	}

	public void shutdown() {
		if (closed)
			return;
		for (UUID id : new ArrayList<>(playtimeSessionStartedAt.keySet()))
			flushPlaytime(id, true);
		closed = true;
		for (PlayerStats stats : records.values())
			repository.save(stats);
		playtimeSessionStartedAt.clear();
		contributions.clear();
		arrowCooldowns.clear();
		pendingNames.clear();
		leaderboardCache.clear();
	}

	private void broadcast(String path, Map<String, String> values) {
		for (String line : messages.getList(path))
			Bukkit.broadcastMessage(messages.format(line, values));
	}

	private void sendList(Player player, String path, Map<String, String> values) {
		for (String line : messages.getList(path))
			player.sendMessage(messages.format(line, values));
	}

	private static Map<String, String> values(String... pairs) {
		Map<String, String> result = new HashMap<>();
		for (int i = 0; i + 1 < pairs.length; i += 2)
			result.put(pairs[i], pairs[i + 1]);
		return result;
	}

	private static long safeAdd(long a, long b) {
		return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
	}

	private static final class DamageContribution {
		private double damage;
		private long lastDamageAt;
		private String name = "Unknown";
	}
}
