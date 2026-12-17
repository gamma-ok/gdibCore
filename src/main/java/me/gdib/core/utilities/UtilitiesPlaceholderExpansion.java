package me.gdib.core.utilities;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.gdib.core.kernel.CoreContext;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.utilities.service.PlaytimeService;

/**
 * Unified %gdib_*% PlaceholderAPI expansion.
 * Utilities owns the expansion so playtime remains available even when the
 * Statistic module is disabled; statistic placeholders are delegated when
 * that module is enabled.
 */
public final class UtilitiesPlaceholderExpansion extends PlaceholderExpansion {
    private static final Pattern STATISTICS_LEADERBOARD_PATTERN = Pattern.compile(
            "top_statistics_(kills|deaths|assists|kdr|killstreak|best-killstreak|level|xp)_([1-9]|10)_(name|value)");
    /** Legacy aliases retained so existing scoreboards do not break after the naming standardization. */
    private static final Pattern LEGACY_STATISTICS_LEADERBOARD_PATTERN = Pattern.compile(
            "top_(kills|deaths|assists|kdr|killstreak|best-killstreak|level|xp)_([1-9]|10)_(name|value)");
    private static final Pattern ECONOMY_LEADERBOARD_PATTERN = Pattern.compile(
            "top_economy_balance_([1-9]|10)_(name|value)");
    private static final Pattern ECONOMY_SHORT_LEADERBOARD_PATTERN = Pattern.compile(
            "top_economy_balance_short_([1-9]|10)_(name|value)");
    private static final Pattern CLAN_LEADERBOARD_PATTERN = Pattern.compile(
            "top_clans_(points|kills|deaths|kdr|koths|level|xp|best-killstreak|online)_([1-9]|10)_(name|value|total|members)");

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

        String normalizedParams = params.toLowerCase(java.util.Locale.ROOT);

        Matcher economyTop = ECONOMY_LEADERBOARD_PATTERN.matcher(normalizedParams);
        boolean shortEconomyTop = false;
        if (!economyTop.matches()) {
            economyTop = ECONOMY_SHORT_LEADERBOARD_PATTERN.matcher(normalizedParams);
            shortEconomyTop = economyTop.matches();
        }
        if (economyTop.matches()) {
            EconomyService economy = core.getOptionalService(EconomyService.class).orElse(null);
            if (economy == null || !economy.isAvailable()) {
                return "name".equals(economyTop.group(2)) ? "---" : "0";
            }
            int index = Integer.parseInt(economyTop.group(1)) - 1;
            java.util.List<me.gdib.core.economy.model.EconomyAccountEntry> top = economy.getTopBalances(10);
            if (index < 0 || index >= top.size()) {
                return "name".equals(economyTop.group(2)) ? "---" : "0";
            }
            me.gdib.core.economy.model.EconomyAccountEntry entry = top.get(index);
            if ("name".equals(economyTop.group(2))) return entry.getName();
            double balance = entry.getBalance();
            return Double.isFinite(balance)
                    ? (shortEconomyTop ? compactBalance(balance)
                            : java.math.BigDecimal.valueOf(balance).stripTrailingZeros().toPlainString()) : "0";
        }

        Matcher clanTop = CLAN_LEADERBOARD_PATTERN.matcher(normalizedParams);
        if (clanTop.matches()) {
            ClanService clans = core.getOptionalService(ClanService.class).orElse(null);
            String field = clanTop.group(3);
            if (clans == null || !clans.isReady()) return "name".equals(field) ? "---" : "0";
            java.util.List<Clan> ordered = new java.util.ArrayList<>(clans.getAllClans());
            final String type = clanTop.group(1);
            ordered.sort((a, b) -> {
                int comparison = Double.compare(clanMetric(b, type), clanMetric(a, type));
                return comparison != 0 ? comparison : a.getName().compareToIgnoreCase(b.getName());
            });
            int index = Integer.parseInt(clanTop.group(2)) - 1;
            if (index >= ordered.size()) return "name".equals(field) ? "---" : "0";
            Clan entry = ordered.get(index);
            if ("name".equals(field)) return entry.getName();
            if ("online".equals(type)) {
                int online = (int) clanMetric(entry, "online");
                if ("value".equals(field)) return String.valueOf(online);
                if ("total".equals(field)) return String.valueOf(entry.getMemberCount());
                if ("members".equals(field)) return online + "/" + entry.getMemberCount();
            }
            if ("value".equals(field)) return clanMetricText(entry, type);
            if ("total".equals(field)) return "0";
            if ("members".equals(field)) return "0";
            return "0";
        }

        if (normalizedParams.startsWith("clans_")) {
            UUID id = player == null ? null : player.getUniqueId();
            ClanService clans = core.getOptionalService(ClanService.class).orElse(null);
            Clan clan = clans == null || !clans.isReady() || id == null
                    ? null : clans.getClanByMember(id).orElse(null);
            String key = params.substring("clans_".length()).toLowerCase(java.util.Locale.ROOT);
            if ("name".equals(key)) return clan == null ? "" : clan.getName();
            if ("tag".equals(key)) return clan == null || clan.getTag() == null ? "" : clan.getTag();
            if ("display".equals(key)) {
                if (clan == null) return "&cNone";
                ClansConfig config = core.getOptionalService(ClansConfig.class).orElse(null);
                String color = config == null ? "&7" : config.getClanDisplayColor();
                boolean brackets = config != null && config.isClanDisplayBrackets();
                String identity = clan.getTag() == null || clan.getTag().trim().isEmpty()
                        ? clan.getName() : clan.getTag();
                return brackets ? color + "[" + identity + color + "]" : color + identity;
            }
            return "";
        }

        UUID id = player == null ? null : player.getUniqueId();
        if ("balance".equals(normalizedParams) || "balance_short".equals(normalizedParams)) {
            if (id == null) return "0";
            EconomyService economy = core.getOptionalService(EconomyService.class).orElse(null);
            if (economy == null || !economy.isAvailable() || !economy.hasAccount(id)) return "0";
            double balance = economy.getBalance(id);
            if (!Double.isFinite(balance)) return "0";
            if ("balance".equals(normalizedParams)) {
                return java.math.BigDecimal.valueOf(balance).stripTrailingZeros().toPlainString();
            }
            return compactBalance(balance);
        }

        StatsService stats = core.getOptionalService(StatsService.class).orElse(null);
        Matcher statisticsTop = STATISTICS_LEADERBOARD_PATTERN.matcher(normalizedParams);
        if (!statisticsTop.matches()) {
            statisticsTop = LEGACY_STATISTICS_LEADERBOARD_PATTERN.matcher(normalizedParams);
        }
        if (statisticsTop.matches()) {
            if (stats == null || !stats.isReady()) {
                return "name".equals(statisticsTop.group(3)) ? "---" : "0";
            }
            return stats.getLeaderboardPlaceholder(statisticsTop.group(1),
                    Integer.parseInt(statisticsTop.group(2)), statisticsTop.group(3));
        }
        if (stats == null || !stats.isReady()) return "0";

        return id == null ? "0" : stats.getPlaceholder(id, params);
    }


    /** Formats balances using compact international suffixes (k, M, B, T). */
    private static String compactBalance(double amount) {
        java.math.BigDecimal value = java.math.BigDecimal.valueOf(amount);
        java.math.BigDecimal absolute = value.abs();
        String[] suffixes = {"", "k", "M", "B", "T"};
        java.math.BigDecimal thousand = java.math.BigDecimal.valueOf(1000L);
        int tier = 0;
        while (absolute.compareTo(thousand) >= 0 && tier < suffixes.length - 1) {
            value = value.divide(thousand, 2, java.math.RoundingMode.HALF_UP);
            absolute = value.abs();
            tier++;
        }
        return value.stripTrailingZeros().toPlainString() + suffixes[tier];
    }

    private static double clanMetric(Clan clan, String type) {
        switch (type) {
        case "points": return clan.getPoints();
        case "kills": return clan.getKills();
        case "deaths": return clan.getDeaths();
        case "kdr": return clan.getDeaths() == 0 ? clan.getKills() : (double) clan.getKills() / clan.getDeaths();
        case "koths": return clan.getKothCaptures();
        case "level": return clan.getLevel();
        case "xp": return clan.getTotalXp();
        case "best-killstreak":
            long best = 0L;
            for (me.gdib.core.modules.clans.model.ClanMember member : clan.getMembers().values()) best = Math.max(best, member.getBestKillstreak());
            return best;
        case "online":
            int online = 0;
            for (UUID memberId : clan.getMembers().keySet()) if (org.bukkit.Bukkit.getPlayer(memberId) != null) online++;
            return online;
        default: return 0.0;
        }
    }

    private static String clanMetricText(Clan clan, String type) {
        double value = clanMetric(clan, type);
        if ("points".equals(type) || "kdr".equals(type)) return String.format(java.util.Locale.US, "%.2f", value);
        return String.valueOf((long) value);
    }

}
