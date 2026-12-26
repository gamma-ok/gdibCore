package me.gdib.core.modules.statistics.model;

import java.util.List;
import me.gdib.core.modules.statistics.config.LevelsConfig;
import me.gdib.core.common.progression.LevelProgression;

/** Derived presentation data for a persisted level and its current XP progress. */
public final class LevelProgress {
	private final int level;
	private final long xpIntoLevel, xpForNext, xpToNext;
	private final int percentage;
	private final String progressBar, levelTag;

	public LevelProgress(int currentLevel, long currentXp, LevelsConfig config) {
		this.level = Math.max(1, currentLevel);
		this.xpIntoLevel = Math.max(0L, currentXp);
		this.xpForNext = Math.max(1L, requiredForLevel((long) level + 1L, config) - requiredForLevel(level, config));
		this.xpToNext = Math.max(0L, xpForNext - xpIntoLevel);
		this.percentage = (int) Math.min(100L, Math.round((double) xpIntoLevel * 100.0D / xpForNext));
		int completed = (int) Math.min(config.getProgressBlocks(), Math.floor((percentage / 100.0D) * config.getProgressBlocks()));
		StringBuilder bar = new StringBuilder();
		for (int i = 0; i < config.getProgressBlocks(); i++) bar.append(i < completed ? config.getCompletedColor() : config.getIncompleteColor()).append(config.getIdentifier());
		this.progressBar = bar.toString();
		List<LevelsConfig.Range> ranges = config.getRanges();
		int rangeIndex = (int) (((long) level - 1L) / config.getRangeSize() % ranges.size());
		LevelsConfig.Range range = ranges.get(rangeIndex);
		String tagContent = range.getColor() + level + range.getSymbol();
		if (config.isBracketsEnabled()) {
			String bracketColor = config.isBracketsInheritColor() ? range.getColor() : config.getBracketColor();
			this.levelTag = bracketColor + config.getBracketOpening() + tagContent
					+ bracketColor + config.getBracketClosing() + org.bukkit.ChatColor.RESET;
		} else {
			this.levelTag = tagContent + org.bukkit.ChatColor.RESET;
		}
	}

	/** Cumulative XP threshold for the supplied level (level 1 starts at zero). */
	public static long requiredForLevel(long level, LevelsConfig config) {
		return LevelProgression.requiredToReachLevel(level, config.getBaseXp(), config.getIncreasePerLevel());
	}

	public int getLevel() {
		return level;
	}

	public long getXpIntoLevel() {
		return xpIntoLevel;
	}

	public long getXpForNext() {
		return xpForNext;
	}

	public long getXpToNext() {
		return xpToNext;
	}

	public int getPercentage() {
		return percentage;
	}

	public String getProgressBar() {
		return progressBar;
	}

	public String getLevelTag() {
		return levelTag;
	}
}
