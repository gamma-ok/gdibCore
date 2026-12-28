package me.gdib.core.modules.statistics.config;

import org.bukkit.configuration.file.FileConfiguration;

/** Immutable, validated view of the Stats module configuration. */
public final class StatsConfig {
	private final boolean kills, deaths, assists, killstreak, bestKillstreak, kothCaptures;
	private final boolean kothCaptureXpEnabled;
	private final long kothCaptureXp;
	private final boolean leaderboard, killstreakBroadcast, lostBroadcast;
	private final int minimumStreak, broadcastInterval, assistWindowSeconds;
	private final boolean deathPenaltyEnabled;
	private final long deathPenaltyXp;
	private final boolean killXp, assistXp, arrowXp, arrowCooldownEnabled;
	private final long baseKillXp, assistAmount, arrowAmount;
	private final int arrowCooldownSeconds;

	private StatsConfig(FileConfiguration c, java.util.function.Consumer<String> warning) {
		kills = c.getBoolean("statistics.kills", true);
		deaths = c.getBoolean("statistics.deaths", true);
		assists = c.getBoolean("statistics.assists", true);
		killstreak = c.getBoolean("statistics.killstreak", true);
		bestKillstreak = c.getBoolean("statistics.best-killstreak", true);
		kothCaptures = c.getBoolean("statistics.koth-captures", true);
		kothCaptureXpEnabled = c.getBoolean("experience.rewards.koth-capture.enabled", true);
		kothCaptureXp = nonNegative(c.getLong("experience.rewards.koth-capture.xp", 200L), "koth-capture.xp", warning);
		leaderboard = c.getBoolean("leaderboard.enabled", true);

		killstreakBroadcast = c.getBoolean("killstreak.broadcast.enabled", true);
		lostBroadcast = c.getBoolean("killstreak.lost-broadcast.enabled", true);
		minimumStreak = Math.max(1, c.getInt("killstreak.broadcast.minimum-streak", 5));
		broadcastInterval = Math.max(1, c.getInt("killstreak.broadcast.interval", 5));

		killXp = c.getBoolean("experience.rewards.kill.enabled", true);
		baseKillXp = nonNegative(c.getLong("experience.rewards.kill.xp", 25), "kill.xp", warning);


		assistXp = c.getBoolean("experience.rewards.assist.enabled", true);
		assistAmount = nonNegative(c.getLong("experience.rewards.assist.xp", 10), "assist.xp", warning);
		assistWindowSeconds = Math.max(1, c.getInt("experience.rewards.assist.assist-time", 10));

		arrowXp = c.getBoolean("experience.rewards.arrow-hit.enabled", true);
		arrowAmount = nonNegative(c.getLong("experience.rewards.arrow-hit.xp", 2), "arrow-hit.xp", warning);
		arrowCooldownEnabled = c.getBoolean("experience.rewards.arrow-hit.cooldown.enabled", true);
		arrowCooldownSeconds = Math.max(0, c.getInt("experience.rewards.arrow-hit.cooldown.duration", 3));
		deathPenaltyEnabled = c.getBoolean("experience.penalties.death.enabled", true);
		deathPenaltyXp = nonNegative(c.getLong("experience.penalties.death.xp", 5), "death.xp", warning);
	}

	public static StatsConfig load(FileConfiguration c, java.util.function.Consumer<String> warning) {
		return new StatsConfig(c, warning);
	}

	private static long nonNegative(long value, String path, java.util.function.Consumer<String> warning) {
		if (value >= 0)
			return value;
		warning.accept("Negative value at '" + path + "'; using 0.");
		return 0;
	}

	public boolean isDeathPenaltyEnabled() { return deathPenaltyEnabled; }
	public long getDeathPenaltyXp() { return deathPenaltyEnabled ? deathPenaltyXp : 0L; }

	public boolean isKillsEnabled() {
		return kills;
	}

	public boolean isKothCapturesEnabled() { return kothCaptures; }
	public boolean isKothCaptureXpEnabled() { return kothCaptureXpEnabled; }
	public long getKothCaptureXp() { return kothCaptureXpEnabled ? kothCaptureXp : 0L; }

	public boolean isDeathsEnabled() {
		return deaths;
	}

	public boolean isAssistsEnabled() {
		return assists;
	}

	public boolean isKillstreakEnabled() {
		return killstreak;
	}

	public boolean isBestKillstreakEnabled() {
		return bestKillstreak;
	}

	public boolean isLeaderboardEnabled() {
		return leaderboard;
	}

	public boolean isKillstreakBroadcastEnabled() {
		return killstreakBroadcast;
	}

	public boolean isLostBroadcastEnabled() {
		return lostBroadcast;
	}

	public int getMinimumStreak() {
		return minimumStreak;
	}

	public int getBroadcastInterval() {
		return broadcastInterval;
	}

	public int getAssistWindowSeconds() {
		return assistWindowSeconds;
	}

	public boolean isKillXpEnabled() {
		return killXp;
	}

	public long getBaseKillXp() {
		return baseKillXp;
	}

	public boolean isAssistXpEnabled() {
		return assistXp;
	}

	public long getAssistAmount() {
		return assistAmount;
	}

	public boolean isArrowXpEnabled() {
		return arrowXp;
	}

	public long getArrowAmount() {
		return arrowAmount;
	}

	public boolean isArrowCooldownEnabled() {
		return arrowCooldownEnabled;
	}

	public int getArrowCooldownSeconds() {
		return arrowCooldownSeconds;
	}
}
