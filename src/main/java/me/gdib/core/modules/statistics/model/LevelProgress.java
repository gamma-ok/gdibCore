package me.gdib.core.modules.statistics.model;

import java.util.List;
import me.gdib.core.modules.statistics.config.LevelsConfig;

/** Derived level information. No level values are stored in the database. */
public final class LevelProgress {
	private final int level;
	private final long xpIntoLevel, xpForNext, xpToNext;
	private final int percentage;
	private final String progressBar, levelTag;

	public LevelProgress(long totalXp, LevelsConfig config) {
		long xp = Math.max(0, totalXp);
		long low = 1, high = 2;
		while (requiredForLevel(high, config) <= xp && high < Integer.MAX_VALUE) {
			low = high;
			high = Math.min((long) Integer.MAX_VALUE, high * 2L);
			if (high == low)
				break;
		}
		while (low + 1 < high) {
			long mid = low + (high - low) / 2;
			if (requiredForLevel(mid, config) <= xp)
				low = mid;
			else
				high = mid;
		}
		this.level = (int) low;
		long currentStart = requiredForLevel(low, config);
		long nextStart = requiredForLevel(Math.min((long) Integer.MAX_VALUE, low + 1), config);
		this.xpIntoLevel = Math.max(0, xp - currentStart);
		this.xpForNext = Math.max(1, nextStart - currentStart);
		this.xpToNext = Math.max(0, nextStart - xp);
		this.percentage = (int) Math.min(100, (xpIntoLevel * 100.0D) / xpForNext);

		int completed = (int) Math.min(config.getProgressBlocks(),
				Math.floor((percentage / 100.0D) * config.getProgressBlocks()));
		StringBuilder bar = new StringBuilder();
		for (int i = 0; i < config.getProgressBlocks(); i++) {
			bar.append(i < completed ? config.getCompletedColor() : config.getIncompleteColor())
					.append(config.getIdentifier());
		}
		this.progressBar = bar.toString();

		List<LevelsConfig.Range> ranges = config.getRanges();
		// Each configured range represents a tier (1-10, 11-20, etc.).
		// The tier selects the color and symbol, but the displayed number
		// always remains the player's actual level (1, 2, ... 70, 71, ...).
		long levelOffset = (long) level - 1L;
		int rangeIndex = (int) ((levelOffset / config.getRangeSize()) % ranges.size());
		LevelsConfig.Range range = ranges.get(rangeIndex);
		String tagContent = level + range.getSymbol();
		this.levelTag = range.getColor() + (config.isBracketsEnabled() ? "[" + tagContent + "]" : tagContent);
	}

	/** Total XP needed to reach the supplied level (level 1 starts at zero). */
	public static long requiredForLevel(long level, LevelsConfig config) {
		if (level <= 1)
			return 0;
		long steps = level - 1;
		// Saturating arithmetic prevents overflow at very high levels.
		long first;
		try {
			first = Math.multiplyExact(steps, config.getBaseXp());
		} catch (ArithmeticException ex) {
			return Long.MAX_VALUE;
		}
		long triangular;
		try {
			triangular = Math.multiplyExact(steps, steps - 1) / 2L;
		} catch (ArithmeticException ex) {
			return Long.MAX_VALUE;
		}
		long increment;
		try {
			increment = Math.multiplyExact(triangular, config.getIncreasePerLevel());
		} catch (ArithmeticException ex) {
			return Long.MAX_VALUE;
		}
		if (Long.MAX_VALUE - first < increment)
			return Long.MAX_VALUE;
		return first + increment;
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
