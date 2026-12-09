package me.gdib.core.modules.scoreboard.presentation;

import org.bukkit.ChatColor;

/**
 * Splits a legacy-formatted Minecraft 1.8 sidebar line into the three visible
 * segments available through a scoreboard team: prefix (16), team entry
 * (16 visible characters) and suffix (16). The team entry may contain extra
 * formatting tokens used to keep otherwise identical lines unique.
 */
public final class ScoreboardLineSplitter {

    public static final int PREFIX_LIMIT = 16;
    public static final int ENTRY_CONTENT_LIMIT = 16;
    public static final int SUFFIX_LIMIT = 16;

    private ScoreboardLineSplitter() { }

    public static SplitLine split(String line) {
        if (line == null) throw new IllegalArgumentException("Scoreboard line cannot be null");

        String prefix = takeTokens(line, PREFIX_LIMIT);
        String remaining = line.substring(prefix.length());

        String entryContent = takeTokens(remaining, ENTRY_CONTENT_LIMIT);
        String entry = ChatColor.getLastColors(prefix) + entryContent;
        remaining = remaining.substring(entryContent.length());

        String carryFormatting = ChatColor.getLastColors(prefix + entryContent);
        int suffixContentLimit = Math.max(0, SUFFIX_LIMIT - carryFormatting.length());
        String suffixContent = takeTokens(remaining, suffixContentLimit);
        String suffix = carryFormatting + suffixContent;
        boolean truncated = suffixContent.length() < remaining.length();

        return new SplitLine(prefix, entry, suffix, truncated, line.length(), prefix.length(),
                entryContent.length(), suffix.length(), carryFormatting.length());
    }

    private static String takeTokens(String value, int maxLength) {
        if (maxLength <= 0 || value.isEmpty()) return "";
        int cursor = 0;
        while (cursor < value.length()) {
            int tokenLength = tokenLengthAt(value, cursor);
            if (cursor + tokenLength > maxLength) break;
            cursor += tokenLength;
        }
        return value.substring(0, cursor);
    }

    private static int tokenLengthAt(String value, int index) {
        return value.charAt(index) == ChatColor.COLOR_CHAR && index + 1 < value.length() ? 2 : 1;
    }

    public static String truncateSafely(String value, int maxLength) {
        return value == null ? "" : takeTokens(value, maxLength);
    }

    public static final class SplitLine {
        private final String prefix;
        private final String entry;
        private final String suffix;
        private final boolean truncated;
        private final int originalLength;
        private final int prefixLength;
        private final int entryLength;
        private final int suffixLength;
        private final int repeatedFormattingLength;

        private SplitLine(String prefix, String entry, String suffix, boolean truncated, int originalLength,
                int prefixLength, int entryLength, int suffixLength, int repeatedFormattingLength) {
            this.prefix = prefix;
            this.entry = entry;
            this.suffix = suffix;
            this.truncated = truncated;
            this.originalLength = originalLength;
            this.prefixLength = prefixLength;
            this.entryLength = entryLength;
            this.suffixLength = suffixLength;
            this.repeatedFormattingLength = repeatedFormattingLength;
        }

        public String getPrefix() { return prefix; }
        public String getEntry() { return entry; }
        public String getSuffix() { return suffix; }
        public boolean isTruncated() { return truncated; }
        public int getOriginalLength() { return originalLength; }
        public int getPrefixLength() { return prefixLength; }
        public int getEntryLength() { return entryLength; }
        public int getSuffixLength() { return suffixLength; }
        public int getRepeatedFormattingLength() { return repeatedFormattingLength; }
    }
}
