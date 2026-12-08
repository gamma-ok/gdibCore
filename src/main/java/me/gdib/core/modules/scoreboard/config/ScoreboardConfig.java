package me.gdib.core.modules.scoreboard.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Immutable, validated view of the Scoreboard module's main configuration. */
public final class ScoreboardConfig {

    private final boolean rotationEnabled;
    private final int rotationIntervalSeconds;
    private final List<String> boardIds;

    private final boolean titleAnimationEnabled;
    private final double titleAnimationIntervalSeconds;
    private final List<String> titleFrames;

    private final boolean footerAnimationEnabled;
    private final double footerAnimationIntervalSeconds;
    private final List<String> footerFrames;

    private final List<String> cooldownSectionLines;

    private ScoreboardConfig(boolean rotationEnabled, int rotationIntervalSeconds, List<String> boardIds,
            boolean titleAnimationEnabled, double titleAnimationIntervalSeconds, List<String> titleFrames,
            boolean footerAnimationEnabled, double footerAnimationIntervalSeconds, List<String> footerFrames,
            List<String> cooldownSectionLines) {
        this.rotationEnabled = rotationEnabled;
        this.rotationIntervalSeconds = rotationIntervalSeconds;
        this.boardIds = Collections.unmodifiableList(boardIds);
        this.titleAnimationEnabled = titleAnimationEnabled;
        this.titleAnimationIntervalSeconds = titleAnimationIntervalSeconds;
        this.titleFrames = Collections.unmodifiableList(titleFrames);
        this.footerAnimationEnabled = footerAnimationEnabled;
        this.footerAnimationIntervalSeconds = footerAnimationIntervalSeconds;
        this.footerFrames = Collections.unmodifiableList(footerFrames);
        this.cooldownSectionLines = Collections.unmodifiableList(cooldownSectionLines);
    }

    public static ScoreboardConfig load(FileConfiguration yaml) {
        Objects.requireNonNull(yaml, "Scoreboard configuration cannot be null");

        ConfigurationSection rotation = yaml.getConfigurationSection("rotation");
        boolean rotationEnabled = rotation != null && rotation.getBoolean("enabled", true);
        int rotationInterval = rotation == null ? 10 : rotation.getInt("interval", 10);
        if (rotationInterval <= 0) {
            throw new IllegalArgumentException("rotation.interval must be greater than zero");
        }

        List<String> boardIds = new ArrayList<>();
        List<String> configuredBoards = yaml.getStringList("boards");
        for (String id : configuredBoards) {
            if (id == null || !id.matches("[a-zA-Z0-9_-]+")) {
                throw new IllegalArgumentException("Invalid board identifier: " + id);
            }
            String normalized = id.toLowerCase(java.util.Locale.ROOT);
            if (boardIds.contains(normalized)) {
                throw new IllegalArgumentException("Duplicate board identifier: " + id);
            }
            boardIds.add(normalized);
        }
        if (boardIds.isEmpty()) {
            throw new IllegalArgumentException("At least one board identifier must be configured in boards");
        }

        Animation title = readAnimation(yaml, "title-animation", 0.3D);
        Animation footer = readAnimation(yaml, "footer-animation", 1.5D);
        List<String> cooldownLines = yaml.getStringList("cooldown-section.lines");

        return new ScoreboardConfig(rotationEnabled, rotationInterval, boardIds,
                title.enabled, title.interval, title.frames,
                footer.enabled, footer.interval, footer.frames, cooldownLines);
    }

    private static Animation readAnimation(FileConfiguration yaml, String path, double defaultInterval) {
        ConfigurationSection section = yaml.getConfigurationSection(path);
        if (section == null) {
            return new Animation(false, defaultInterval, Collections.emptyList());
        }
        boolean enabled = section.getBoolean("enabled", false);
        double interval = section.getDouble("interval", defaultInterval);
        if (interval <= 0.0D || Double.isNaN(interval) || Double.isInfinite(interval)) {
            throw new IllegalArgumentException(path + ".interval must be a finite value greater than zero");
        }
        List<String> frames = new ArrayList<>(section.getStringList("lines"));
        if (enabled && frames.isEmpty()) {
            throw new IllegalArgumentException(path + ".lines must contain at least one frame when enabled");
        }
        return new Animation(enabled, interval, frames);
    }

    private static final class Animation {
        private final boolean enabled;
        private final double interval;
        private final List<String> frames;
        private Animation(boolean enabled, double interval, List<String> frames) {
            this.enabled = enabled;
            this.interval = interval;
            this.frames = frames;
        }
    }

    public boolean isRotationEnabled() { return rotationEnabled; }
    public int getRotationIntervalSeconds() { return rotationIntervalSeconds; }
    public List<String> getBoardIds() { return boardIds; }
    public boolean isTitleAnimationEnabled() { return titleAnimationEnabled; }
    public double getTitleAnimationIntervalSeconds() { return titleAnimationIntervalSeconds; }
    public List<String> getTitleFrames() { return titleFrames; }
    public boolean isFooterAnimationEnabled() { return footerAnimationEnabled; }
    public double getFooterAnimationIntervalSeconds() { return footerAnimationIntervalSeconds; }
    public List<String> getFooterFrames() { return footerFrames; }
    public List<String> getCooldownSectionLines() { return cooldownSectionLines; }
}
