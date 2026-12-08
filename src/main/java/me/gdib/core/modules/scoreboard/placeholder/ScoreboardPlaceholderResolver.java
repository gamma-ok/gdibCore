package me.gdib.core.modules.scoreboard.placeholder;

import java.util.Objects;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.clip.placeholderapi.PlaceholderAPI;
import me.gdib.core.common.placeholder.PlaceholderManager;

/** Resolves gdibCore placeholders first and PlaceholderAPI placeholders second. */
public final class ScoreboardPlaceholderResolver {

    private final PlaceholderManager placeholderManager;
    private final Logger logger;
    private final boolean placeholderApiEnabled;
    private boolean warnedPlaceholderApiFailure;

    public ScoreboardPlaceholderResolver(PlaceholderManager placeholderManager, Logger logger) {
        this.placeholderManager = Objects.requireNonNull(placeholderManager, "PlaceholderManager cannot be null");
        this.logger = Objects.requireNonNull(logger, "Logger cannot be null");
        this.placeholderApiEnabled = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
    }

    public String resolve(Player player, String input) {
        Objects.requireNonNull(player, "Player cannot be null");
        Objects.requireNonNull(input, "Placeholder input cannot be null");
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Scoreboard placeholders must be resolved on the main server thread.");
        }

        String result = placeholderManager.parse(player, input);
        if (!placeholderApiEnabled) {
            return result;
        }

        try {
            return PlaceholderAPI.setPlaceholders(player, result);
        } catch (RuntimeException exception) {
            if (!warnedPlaceholderApiFailure) {
                warnedPlaceholderApiFailure = true;
                logger.warning("Could not resolve PlaceholderAPI placeholders for Scoreboard: "
                        + exception.getMessage());
            }
            return result;
        }
    }

    public boolean isPlaceholderApiEnabled() {
        return placeholderApiEnabled;
    }
}
