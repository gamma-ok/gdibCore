package me.gdib.core.modules.clans.model;

import java.util.Objects;
import java.util.UUID;

/** Persistent membership data for one player. */
public final class ClanMember {
    private final UUID uniqueId;
    private String name;
    private String rankId;
    private final long joinedAt;
    private double contributedPoints;
    private long kills;
    private long bestKillstreak;

    public ClanMember(UUID uniqueId, String name, String rankId, long joinedAt, double contributedPoints,
            long kills, long bestKillstreak) {
        this.uniqueId = Objects.requireNonNull(uniqueId, "Member UUID cannot be null");
        setName(name);
        setRankId(rankId);
        if (joinedAt < 0L || kills < 0L || bestKillstreak < 0L)
            throw new IllegalArgumentException("Member timestamps and statistics cannot be negative");
        if (!Double.isFinite(contributedPoints))
            throw new IllegalArgumentException("Member point contribution must be finite");
        this.joinedAt = joinedAt;
        this.contributedPoints = contributedPoints;
        this.kills = kills;
        this.bestKillstreak = bestKillstreak;
    }

    public UUID getUniqueId() { return uniqueId; }
    public String getName() { return name; }
    public String getRankId() { return rankId; }
    public long getJoinedAt() { return joinedAt; }
    public double getContributedPoints() { return contributedPoints; }
    public long getKills() { return kills; }
    public long getBestKillstreak() { return bestKillstreak; }

    public void setName(String name) {
        if (name == null || name.trim().isEmpty())
            throw new IllegalArgumentException("Member name cannot be empty");
        this.name = name.trim();
    }

    public void setRankId(String rankId) {
        if (rankId == null || rankId.trim().isEmpty())
            throw new IllegalArgumentException("Member rank cannot be empty");
        this.rankId = rankId.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public void resetContributedPoints() { contributedPoints = 0.0; }

    public void addContributedPoints(double amount) {
        if (!Double.isFinite(amount))
            throw new IllegalArgumentException("Point contribution must be finite");
        double result = contributedPoints + amount;
        if (!Double.isFinite(result))
            throw new IllegalStateException("Point contribution overflow");
        contributedPoints = result;
    }

    public void addKill() { kills = Math.addExact(kills, 1L); }

    public void recordKill(long currentKillstreak) {
        addKill();
        recordBestKillstreak(currentKillstreak);
    }

    public void recordBestKillstreak(long value) {
        if (value < 0L)
            throw new IllegalArgumentException("Killstreak cannot be negative");
        bestKillstreak = Math.max(bestKillstreak, value);
    }
}
