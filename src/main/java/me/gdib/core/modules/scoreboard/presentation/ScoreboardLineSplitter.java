package me.gdib.core.modules.scoreboard.presentation;

import org.bukkit.ChatColor;

/**
 * Splits legacy-formatted text into the prefix and suffix fields supported by
 * Minecraft 1.8 scoreboard teams (16 characters each).
 *
 * Formatting pairs are treated as indivisible tokens, so a section sign is
 * never left at the end of either field. Active formatting at the end of the
 * prefix is repeated at the beginning of the suffix.
 */
public final class ScoreboardLineSplitter {

    public static final int PREFIX_LIMIT = 16;
    public static final int SUFFIX_LIMIT = 16;

    private ScoreboardLineSplitter() {
    }

    public static SplitLine split(String line) {
        if (line == null) {
            throw new IllegalArgumentException("Scoreboard line cannot be null");
        }

        String prefix = takeTokens(line, PREFIX_LIMIT);
        String remaining = line.substring(prefix.length());
        String carryFormatting = ChatColor.getLastColors(prefix);
        int suffixContentLimit = Math.max(0, SUFFIX_LIMIT - carryFormatting.length());
        String suffixContent = takeTokens(remaining, suffixContentLimit);
        String suffix = carryFormatting + suffixContent;
        boolean truncated = suffixContent.length() < remaining.length();

        return new SplitLine(prefix, suffix, truncated, line.length(),
                prefix.length(), suffix.length(), carryFormatting.length());
    }

    /** Returns the longest prefix whose complete formatting tokens fit. */
    private static String takeTokens(String value, int maxLength) {
        if (maxLength <= 0 || value.isEmpty()) {
            return "";
        }

        int cursor = 0;
        while (cursor < value.length()) {
            int tokenLength = tokenLengthAt(value, cursor);
            if (cursor + tokenLength > maxLength) {
                break;
            }
            cursor += tokenLength;
        }
        return value.substring(0, cursor);
    }

    private static int tokenLengthAt(String value, int index) {
        if (value.charAt(index) == ChatColor.COLOR_CHAR && index + 1 < value.length()) {
            return 2;
        }
        return 1;
    }

    /** Truncates text to a raw protocol field limit without splitting formatting pairs. */
    public static String truncateSafely(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return takeTokens(value, maxLength);
    }

    public static final class SplitLine {
        private final String prefix;
        private final String suffix;
        private final boolean truncated;
        private final int originalLength;
        private final int prefixLength;
        private final int suffixLength;
        private final int repeatedFormattingLength;

        private SplitLine(String prefix, String suffix, boolean truncated, int originalLength,
                int prefixLength, int suffixLength, int repeatedFormattingLength) {
            this.prefix = prefix;
            this.suffix = suffix;
            this.truncated = truncated;
            this.originalLength = originalLength;
            this.prefixLength = prefixLength;
            this.suffixLength = suffixLength;
            this.repeatedFormattingLength = repeatedFormattingLength;
        }

        public String getPrefix() { return prefix; }
        public String getSuffix() { return suffix; }
        public boolean isTruncated() { return truncated; }
        public int getOriginalLength() { return originalLength; }
        public int getPrefixLength() { return prefixLength; }
        public int getSuffixLength() { return suffixLength; }
        public int getRepeatedFormattingLength() { return repeatedFormattingLength; }
    }
}
