package me.gdib.core.modules.statistics.model;

import java.util.UUID;

/** Mutable main-thread player statistics record. Progress stores only the current level and its XP. */
public final class PlayerStats {
    private final UUID uniqueId;
    private String name;
    private long kills, deaths, assists, killstreak, bestKillstreak, levelXp, kothCaptures;
    private int level = 1;

    public PlayerStats(UUID uniqueId, String name) {
        this.uniqueId = uniqueId;
        this.name = name == null ? "Unknown" : name;
    }
    public UUID getUniqueId() { return uniqueId; }
    public String getName() { return name; }
    public void setName(String name) { if (name != null && !name.isEmpty()) this.name = name; }
    public long getKills() { return kills; }
    public long getDeaths() { return deaths; }
    public long getAssists() { return assists; }
    public long getKillstreak() { return killstreak; }
    public long getBestKillstreak() { return bestKillstreak; }
    public int getLevel() { return level; }
    public long getLevelXp() { return levelXp; }
    public long getKothCaptures() { return kothCaptures; }
    public void addKothCapture() { addKothCaptures(1L); }
    public void addKothCaptures(long amount) { if(amount>0) kothCaptures = safeAdd(kothCaptures, amount); }
    public void setProgression(int level, long levelXp) {
        if (level < 1 || levelXp < 0L) throw new IllegalArgumentException("Invalid player progression");
        this.level = level;
        this.levelXp = levelXp;
    }
    public void penalizeLevelXp(long amount) { if (amount > 0L) levelXp = Math.max(0L, levelXp - Math.min(levelXp, amount)); }
    public void addKill() { kills = safeAdd(kills, 1); }
    public void addDeath() { deaths = safeAdd(deaths, 1); }
    public void addAssist() { assists = safeAdd(assists, 1); }
    public void incrementKillstreak(boolean trackBest) { killstreak = safeAdd(killstreak, 1); if (trackBest) bestKillstreak = Math.max(bestKillstreak, killstreak); }
    public long resetKillstreak() { long old = killstreak; killstreak = 0; return old; }
    public void setStat(String stat, long value) {
        value = Math.max(0, value);
        switch (stat) {
        case "kills": kills = value; break;
        case "deaths": deaths = value; break;
        case "assists": assists = value; break;
        case "killstreak": killstreak = value; break;
        case "best-killstreak": bestKillstreak = value; break;
        case "koth-captures": kothCaptures = value; break;
        default: throw new IllegalArgumentException("Unsupported stat: " + stat);
        }
    }
    public long getStat(String stat) {
        switch (stat) {
        case "kills": return kills;
        case "deaths": return deaths;
        case "assists": return assists;
        case "killstreak": return killstreak;
        case "best-killstreak": return bestKillstreak;
        case "koth-captures": return kothCaptures;
        default: throw new IllegalArgumentException("Unsupported stat: " + stat);
        }
    }
    public void resetAll() { kills = deaths = assists = killstreak = bestKillstreak = levelXp = kothCaptures = 0L; level = 1; }
    private static long safeAdd(long a, long b) { return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b; }
}
