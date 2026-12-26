package me.gdib.core.common.progression;

/** Shared, overflow-safe level progression calculations for players and clans. */
public final class LevelProgression {
    private LevelProgression() { }

    /** Cumulative XP threshold to reach a level; level 1 starts at zero. */
    public static long requiredToReachLevel(long level, long baseXp, long increasePerLevel) {
        if (baseXp <= 0L || increasePerLevel < 0L) throw new IllegalArgumentException("Invalid progression settings");
        if (level <= 1L) return 0L;
        long steps = level - 1L;
        try {
            long base = Math.multiplyExact(steps, baseXp);
            long triangular = Math.multiplyExact(steps, steps - 1L) / 2L;
            return Math.addExact(base, Math.multiplyExact(triangular, increasePerLevel));
        } catch (ArithmeticException overflow) { return Long.MAX_VALUE; }
    }

    /** XP required to advance from {@code level} to the next level. */
    public static long requiredForNextLevel(int level, long baseXp, long increasePerLevel) {
        if (baseXp <= 0L || increasePerLevel < 0L) throw new IllegalArgumentException("Invalid progression settings");
        long step = Math.max(0L, (long) level - 1L);
        try { return Math.addExact(baseXp, Math.multiplyExact(step, increasePerLevel)); }
        catch (ArithmeticException ex) { return Long.MAX_VALUE; }
    }

    /** Adds XP and returns the number of levels gained in logarithmic time. */
    public static int addXp(long[] levelAndProgress, long amount, long baseXp, long increasePerLevel) {
        if (levelAndProgress == null || levelAndProgress.length < 2)
            throw new IllegalArgumentException("Progress state requires level and XP");
        if (baseXp <= 0L || increasePerLevel < 0L)
            throw new IllegalArgumentException("Invalid progression settings");
        if (amount <= 0L) return 0;
        int oldLevel = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, levelAndProgress[0]));
        long progress;
        try { progress = Math.addExact(Math.max(0L, levelAndProgress[1]), amount); }
        catch (ArithmeticException ex) { progress = Long.MAX_VALUE; }
        long maxGain = (long) Integer.MAX_VALUE - oldLevel;
        long low = 0L, high = maxGain;
        while (low < high) {
            long mid = low + (high - low + 1L) / 2L;
            if (costForLevels(oldLevel, mid, baseXp, increasePerLevel) <= progress) low = mid;
            else high = mid - 1L;
        }
        long cost = costForLevels(oldLevel, low, baseXp, increasePerLevel);
        levelAndProgress[0] = oldLevel + low;
        levelAndProgress[1] = progress - cost;
        return (int) low;
    }

    private static long costForLevels(int currentLevel, long count, long baseXp, long increasePerLevel) {
        if (count <= 0L) return 0L;
        try {
            long first = Math.addExact(baseXp, Math.multiplyExact((long) currentLevel - 1L, increasePerLevel));
            long linear = Math.multiplyExact(count, first);
            long triangular = Math.multiplyExact(count, count - 1L) / 2L;
            return Math.addExact(linear, Math.multiplyExact(triangular, increasePerLevel));
        } catch (ArithmeticException overflow) { return Long.MAX_VALUE; }
    }

    /** Applies a penalty to current-level progress only; never decreases the level. */
    public static long penalize(long currentProgress, long penalty) {
        if (penalty <= 0L) return Math.max(0L, currentProgress);
        return Math.max(0L, currentProgress - Math.min(Math.max(0L, currentProgress), penalty));
    }
}
