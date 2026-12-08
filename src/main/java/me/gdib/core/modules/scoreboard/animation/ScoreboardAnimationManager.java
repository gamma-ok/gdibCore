package me.gdib.core.modules.scoreboard.animation;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import me.gdib.core.common.animation.AnimationManager;
import me.gdib.core.modules.scoreboard.config.ScoreboardConfig;

/** Runs the title and footer animations once globally, not once per player. */
public final class ScoreboardAnimationManager {

    private static final String TITLE_KEY = "scoreboard:title";
    private static final String FOOTER_KEY = "scoreboard:footer";

    private final AnimationManager animationManager;
    private final ScoreboardConfig configuration;
    private final Consumer<String> titleUpdater;
    private final Consumer<String> footerUpdater;

    private int titleIndex;
    private int footerIndex;

    public ScoreboardAnimationManager(AnimationManager animationManager, ScoreboardConfig configuration,
            Consumer<String> titleUpdater, Consumer<String> footerUpdater) {
        this.animationManager = Objects.requireNonNull(animationManager, "AnimationManager cannot be null");
        this.configuration = Objects.requireNonNull(configuration, "ScoreboardConfig cannot be null");
        this.titleUpdater = Objects.requireNonNull(titleUpdater, "Title updater cannot be null");
        this.footerUpdater = Objects.requireNonNull(footerUpdater, "Footer updater cannot be null");
    }

    public void start() {
        titleIndex = 0;
        footerIndex = 0;

        if (shouldAnimate(configuration.isTitleAnimationEnabled(), configuration.getTitleFrames())) {
            long interval = toTicks(configuration.getTitleAnimationIntervalSeconds());
            animationManager.start(TITLE_KEY, this::advanceTitle, interval, interval);
        }

        if (shouldAnimate(configuration.isFooterAnimationEnabled(), configuration.getFooterFrames())) {
            long interval = toTicks(configuration.getFooterAnimationIntervalSeconds());
            animationManager.start(FOOTER_KEY, this::advanceFooter, interval, interval);
        }
    }

    public void stop() {
        animationManager.stop(TITLE_KEY);
        animationManager.stop(FOOTER_KEY);
        titleIndex = 0;
        footerIndex = 0;
    }

    public String getCurrentTitle() {
        List<String> frames = configuration.getTitleFrames();
        return frames.isEmpty() ? "gdibCore" : frames.get(titleIndex);
    }

    public String getCurrentFooter() {
        List<String> frames = configuration.getFooterFrames();
        return frames.isEmpty() ? "" : frames.get(footerIndex);
    }

    private void advanceTitle() {
        List<String> frames = configuration.getTitleFrames();
        if (frames.size() < 2) {
            animationManager.stop(TITLE_KEY);
            return;
        }
        titleIndex = (titleIndex + 1) % frames.size();
        titleUpdater.accept(frames.get(titleIndex));
    }

    private void advanceFooter() {
        List<String> frames = configuration.getFooterFrames();
        if (frames.size() < 2) {
            animationManager.stop(FOOTER_KEY);
            return;
        }
        footerIndex = (footerIndex + 1) % frames.size();
        footerUpdater.accept(frames.get(footerIndex));
    }

    private static boolean shouldAnimate(boolean enabled, List<String> frames) {
        return enabled && frames != null && frames.size() > 1;
    }

    private static long toTicks(double seconds) {
        return Math.max(1L, Math.round(seconds * 20.0D));
    }
}
