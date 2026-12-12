package me.gdib.core.modules.statistics;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.gdib.core.modules.statistics.service.StatsService;

/**
 * Exposes Statistic placeholders to chat and other plugins through PlaceholderAPI.
 */
public final class StatisticPlaceholderExpansion extends PlaceholderExpansion {
	private static final Pattern LEADERBOARD_PATTERN = Pattern.compile(
			"top_(kills|deaths|assists|kdr|killstreak|best-killstreak|level|xp)_([1-9]|10)_(name|value)");

	private final JavaPlugin plugin;
	private final StatsService statistic;

	public StatisticPlaceholderExpansion(JavaPlugin plugin, StatsService statistic) {
		this.plugin = plugin;
		this.statistic = statistic;
	}

	@Override
	public String getIdentifier() {
		return "gdib";
	}

	@Override
	public String getAuthor() {
		return "gdib";
	}

	@Override
	public String getVersion() {
		return plugin.getDescription().getVersion();
	}

	@Override
	public boolean persist() {
		return true;
	}

	@Override
	public boolean canRegister() {
		return true;
	}

	@Override
	public String onRequest(OfflinePlayer offlinePlayer, String params) {
		if (params == null || params.isEmpty() || !statistic.isReady())
			return "0";

		Matcher matcher = LEADERBOARD_PATTERN.matcher(params);
		if (matcher.matches()) {
			String type = matcher.group(1);
			int position = Integer.parseInt(matcher.group(2));
			String field = matcher.group(3);
			return statistic.getLeaderboardPlaceholder(type, position, field);
		}

		if (offlinePlayer == null)
			return "0";

		UUID playerId = offlinePlayer.getUniqueId();
		if (playerId == null)
			return "0";

		return statistic.getPlaceholder(playerId, params);
	}
}
