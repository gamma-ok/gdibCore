package me.gdib.core.utilities;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.gdib.core.kernel.CoreContext;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.utilities.service.PlaytimeService;

/**
 * Unified %gdib_*% PlaceholderAPI expansion.
 * Utilities owns the expansion so playtime remains available even when the
 * Statistic module is disabled; statistic placeholders are delegated when
 * that module is enabled.
 */
public final class UtilitiesPlaceholderExpansion extends PlaceholderExpansion {
    private static final Pattern LEADERBOARD_PATTERN = Pattern.compile(
            "top_(kills|deaths|assists|kdr|killstreak|best-killstreak|level|xp)_([1-9]|10)_(name|value)");

    private final JavaPlugin plugin;
    private final CoreContext core;

    public UtilitiesPlaceholderExpansion(JavaPlugin plugin, CoreContext core) {
        this.plugin = plugin;
        this.core = core;
    }

    @Override public String getIdentifier() { return "gdib"; }
    @Override public String getAuthor() { return "gdib"; }
    @Override public String getVersion() { return plugin.getDescription().getVersion(); }
    @Override public boolean persist() { return true; }
    @Override public boolean canRegister() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params == null || params.isEmpty()) return "0";

        if ("playtime".equalsIgnoreCase(params)) {
            if (player == null || player.getUniqueId() == null) return "0s";
            PlaytimeService playtime = core.getOptionalService(PlaytimeService.class).orElse(null);
            return playtime == null || !playtime.isReady() ? "0s"
                    : playtime.getFormattedPlaytime(player.getUniqueId());
        }

        if ("nickname".equalsIgnoreCase(params)) {
            if (player == null || !player.isOnline() || player.getPlayer() == null) return "";
            me.gdib.core.utilities.service.NicknameService nicknames =
                    core.getOptionalService(me.gdib.core.utilities.service.NicknameService.class).orElse(null);
            return nicknames == null ? player.getName() : nicknames.getNickname(player.getPlayer());
        }

        StatsService stats = core.getOptionalService(StatsService.class).orElse(null);
        if (stats == null || !stats.isReady()) return "0";

        Matcher matcher = LEADERBOARD_PATTERN.matcher(params);
        if (matcher.matches()) {
            return stats.getLeaderboardPlaceholder(matcher.group(1),
                    Integer.parseInt(matcher.group(2)), matcher.group(3));
        }

        UUID id = player == null ? null : player.getUniqueId();
        return id == null ? "0" : stats.getPlaceholder(id, params);
    }
}
