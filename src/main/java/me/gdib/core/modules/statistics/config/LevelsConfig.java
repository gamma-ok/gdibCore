package me.gdib.core.modules.statistics.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;

/** Validated XP progression and level presentation settings. */
public final class LevelsConfig {
	public static final class Range {
		private final String color, symbol;

		public Range(String color, String symbol) {
			this.color = color;
			this.symbol = symbol;
		}

		public String getColor() {
			return color;
		}

		public String getSymbol() {
			return symbol;
		}
	}

	private final long baseXp, increasePerLevel;
	private final int rangeSize, progressBlocks;
	private final boolean bracketsEnabled, bracketsInheritColor;
	private final String bracketColor, bracketOpening, bracketClosing;
	private final String identifier, completedColor, incompleteColor;
	private final List<Range> ranges;

	private LevelsConfig(long baseXp, long increasePerLevel, int rangeSize, int progressBlocks, boolean bracketsEnabled,
			boolean bracketsInheritColor, String bracketColor, String bracketOpening, String bracketClosing,
			String identifier, String completedColor, String incompleteColor, List<Range> ranges) {
		this.baseXp = baseXp;
		this.increasePerLevel = increasePerLevel;
		this.rangeSize = rangeSize;
		this.progressBlocks = progressBlocks;
		this.bracketsEnabled = bracketsEnabled;
		this.bracketsInheritColor = bracketsInheritColor;
		this.bracketColor = bracketColor;
		this.bracketOpening = bracketOpening;
		this.bracketClosing = bracketClosing;
		this.identifier = identifier;
		this.completedColor = completedColor;
		this.incompleteColor = incompleteColor;
		this.ranges = Collections.unmodifiableList(ranges);
	}

	public static LevelsConfig load(FileConfiguration c, FileConfiguration moduleConfig,
			java.util.function.Consumer<String> warning) {
		long base = moduleConfig.getLong("experience.progression.base-xp", c.getLong("experience.base-xp", 100));
		long increment = moduleConfig.getLong("experience.progression.increase-per-level", c.getLong("experience.increase-per-level", 25));
		if (base <= 0) {
			warning.accept("statistics experience.progression.base-xp must be positive; using 100.");
			base = 100;
		}
		if (increment < 0) {
			warning.accept("statistics experience.progression.increase-per-level cannot be negative; using 0.");
			increment = 0;
		}
		int rangeSize = Math.max(1, c.getInt("display.range-size", 10));
		boolean legacyBrackets = c.getBoolean("display.tag-brackets", true);
		boolean bracketsEnabled = c.getBoolean("display.tag-brackets.enabled", legacyBrackets);
		boolean bracketsInheritColor = c.getBoolean("display.tag-brackets.inherit-color", false);
		String bracketColor = color(c.getString("display.tag-brackets.color", "&8"));
		String bracketOpening = c.getString("display.tag-brackets.opening", "[");
		String bracketClosing = c.getString("display.tag-brackets.closing", "]");
		if (bracketOpening == null) bracketOpening = "[";
		if (bracketClosing == null) bracketClosing = "]";
		bracketOpening = color(bracketOpening);
		bracketClosing = color(bracketClosing);
		int blocks = Math.max(1, Math.min(100, moduleConfig.getInt("progress-bar.total-blocks", 20)));
		String identifier = moduleConfig.getString("progress-bar.identifier", "|");
		if (identifier == null || identifier.isEmpty())
			identifier = "|";
		String completed = color(moduleConfig.getString("progress-bar.completed-color", "&a"));
		String incomplete = color(moduleConfig.getString("progress-bar.incomplete-color", "&7"));
		List<Range> ranges = new ArrayList<>();
		for (Object raw : c.getList("display.ranges", Collections.emptyList())) {
			if (!(raw instanceof java.util.Map))
				continue;
			@SuppressWarnings("unchecked")
			java.util.Map<String, Object> map = (java.util.Map<String, Object>) raw;
			String color = String.valueOf(map.getOrDefault("color", "&7"));
			String symbol = String.valueOf(map.getOrDefault("symbol", "✧"));
			ranges.add(new Range(color(color), symbol));
		}
		if (ranges.isEmpty()) {
			warning.accept("levels.yml display.ranges is empty; using a default range.");
			ranges.add(new Range(ChatColor.GRAY.toString(), "✧"));
		}
		return new LevelsConfig(base, increment, rangeSize, blocks, bracketsEnabled, bracketsInheritColor, bracketColor, bracketOpening, bracketClosing, identifier, completed, incomplete, ranges);
	}

	private static String color(String value) {
		return ChatColor.translateAlternateColorCodes('&', value == null ? "" : value);
	}

	public long getBaseXp() {
		return baseXp;
	}

	public long getIncreasePerLevel() {
		return increasePerLevel;
	}

	public int getRangeSize() {
		return rangeSize;
	}

	public boolean isBracketsEnabled() { return bracketsEnabled; }
	public boolean isBracketsInheritColor() { return bracketsInheritColor; }
	public String getBracketColor() { return bracketColor; }
	public String getBracketOpening() { return bracketOpening; }
	public String getBracketClosing() { return bracketClosing; }

	public int getProgressBlocks() {
		return progressBlocks;
	}

	public String getIdentifier() {
		return identifier;
	}

	public String getCompletedColor() {
		return completedColor;
	}

	public String getIncompleteColor() {
		return incompleteColor;
	}

	public List<Range> getRanges() {
		return ranges;
	}
}
