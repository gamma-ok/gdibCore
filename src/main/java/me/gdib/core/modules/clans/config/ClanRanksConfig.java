package me.gdib.core.modules.clans.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.modules.clans.model.ClanRank;

/** Loads and validates the independently configurable clan rank ladder. */
public final class ClanRanksConfig {
    private final Map<String, ClanRank> ranks;
    private final ClanRank defaultRank;
    private final ClanRank leaderRank;

    private ClanRanksConfig(FileConfiguration config) {
        Objects.requireNonNull(config, "Clan ranks configuration cannot be null");
        ConfigurationSection section = config.getConfigurationSection("ranks");
        if (section == null)
            throw new IllegalArgumentException("Missing required 'ranks' section in modules/clans/ranks.yml");
        Map<String, ClanRank> loaded = new LinkedHashMap<>();
        ClanRank foundDefault = null;
        ClanRank foundLeader = null;
        java.util.Set<Integer> ladderPositions = new java.util.HashSet<>();
        for (String rawId : section.getKeys(false)) {
            String id = rawId.toLowerCase(Locale.ROOT);
            ConfigurationSection rankSection = section.getConfigurationSection(rawId);
            if (rankSection == null)
                throw new IllegalArgumentException("Rank definition must be a section: " + rawId);
            String displayName = rankSection.getString("display-name");
            int position = rankSection.getInt("ladder-position", Integer.MIN_VALUE);
            if (position == Integer.MIN_VALUE)
                throw new IllegalArgumentException("Missing ladder-position for rank: " + rawId);
            boolean isDefault = rankSection.getBoolean("default", false);
            ClanRank rank = new ClanRank(id, displayName, position, isDefault,
                    new java.util.LinkedHashSet<>(rankSection.getStringList("permissions")));
            if (loaded.put(id, rank) != null)
                throw new IllegalArgumentException("Duplicate clan rank id: " + id);
            if (!ladderPositions.add(position))
                throw new IllegalArgumentException("Clan rank ladder-position must be unique: " + position);
            if (isDefault) {
                if (foundDefault != null)
                    throw new IllegalArgumentException("Only one clan rank can be marked as default");
                foundDefault = rank;
            }
            if ("leader".equals(id)) foundLeader = rank;
        }
        if (foundDefault == null)
            throw new IllegalArgumentException("Exactly one default clan rank must be configured");
        if (foundLeader == null || !foundLeader.getPermissions().contains("ALL"))
            throw new IllegalArgumentException("A 'leader' rank with ALL permissions is required");
        if (foundLeader.getLadderPosition() <= foundDefault.getLadderPosition())
            throw new IllegalArgumentException("Leader rank must be above the default member rank");
        ranks = Collections.unmodifiableMap(loaded);
        defaultRank = foundDefault;
        leaderRank = foundLeader;
    }

    public static ClanRanksConfig load(FileConfiguration config) { return new ClanRanksConfig(config); }
    public Map<String, ClanRank> getRanks() { return ranks; }
    public ClanRank getDefaultRank() { return defaultRank; }
    public ClanRank getLeaderRank() { return leaderRank; }
    public ClanRank getRank(String id) { return id == null ? null : ranks.get(id.toLowerCase(Locale.ROOT)); }
}
