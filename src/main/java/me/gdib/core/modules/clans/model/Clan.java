package me.gdib.core.modules.clans.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Mutable clan aggregate. All mutations are intended to run on the Bukkit primary thread. */
public final class Clan {
    private final UUID uniqueId;
    private String name;
    private String tag;
    private UUID leaderId;
    private final long createdAt;
    private final Map<UUID, ClanMember> members;
    private final Set<UUID> allies;
    private final Set<UUID> outgoingAllianceRequests;
    private final List<ClanInvitation> invitations;
    private double points;
    private long totalXp;
    private long levelXp;
    private int level;
    private long kills;
    private long deaths;
    private long kothCaptures;
    private boolean pvpEnabled;

    public Clan(UUID uniqueId, String name, String tag, UUID leaderId, long createdAt, double points,
            long totalXp, long levelXp, int level, long kills, long deaths, long kothCaptures,
            boolean pvpEnabled) {
        this.uniqueId = Objects.requireNonNull(uniqueId, "Clan UUID cannot be null");
        setName(name);
        setTag(tag);
        this.leaderId = Objects.requireNonNull(leaderId, "Clan leader UUID cannot be null");
        if (createdAt < 0L || totalXp < 0L || levelXp < 0L || level < 1 || kills < 0L || deaths < 0L
                || kothCaptures < 0L)
            throw new IllegalArgumentException("Clan timestamps, progression and statistics are invalid");
        if (!Double.isFinite(points))
            throw new IllegalArgumentException("Clan points must be finite");
        this.createdAt = createdAt;
        this.points = points;
        this.totalXp = totalXp;
        this.levelXp = levelXp;
        this.level = level;
        this.kills = kills;
        this.deaths = deaths;
        this.kothCaptures = kothCaptures;
        this.pvpEnabled = pvpEnabled;
        this.members = new LinkedHashMap<>();
        this.allies = new LinkedHashSet<>();
        this.outgoingAllianceRequests = new LinkedHashSet<>();
        this.invitations = new ArrayList<>();
    }

    public UUID getUniqueId() { return uniqueId; }
    public String getName() { return name; }
    public String getTag() { return tag; }
    public UUID getLeaderId() { return leaderId; }
    public long getCreatedAt() { return createdAt; }
    public double getPoints() { return points; }
    public long getTotalXp() { return totalXp; }
    public long getLevelXp() { return levelXp; }
    public int getLevel() { return level; }
    public long getKills() { return kills; }
    public long getDeaths() { return deaths; }
    public long getKothCaptures() { return kothCaptures; }
    public boolean isPvpEnabled() { return pvpEnabled; }
    public Map<UUID, ClanMember> getMembers() { return Collections.unmodifiableMap(members); }
    public Set<UUID> getAllies() { return Collections.unmodifiableSet(allies); }
    public Set<UUID> getOutgoingAllianceRequests() { return Collections.unmodifiableSet(outgoingAllianceRequests); }
    public void addOutgoingAllianceRequest(UUID clanId) { if (clanId == null || uniqueId.equals(clanId)) throw new IllegalArgumentException("Invalid alliance target"); outgoingAllianceRequests.add(clanId); }
    public void removeOutgoingAllianceRequest(UUID clanId) { outgoingAllianceRequests.remove(clanId); }
    public List<ClanInvitation> getInvitations() { return Collections.unmodifiableList(invitations); }
    public int getMemberCount() { return members.size(); }

    public void setName(String name) {
        if (name == null || name.trim().isEmpty())
            throw new IllegalArgumentException("Clan name cannot be empty");
        this.name = name.trim();
    }

    public void setTag(String tag) {
        this.tag = tag == null || tag.trim().isEmpty() ? null : tag;
    }

    public void addInvitation(ClanInvitation invitation) {
        Objects.requireNonNull(invitation, "Invitation cannot be null");
        if (!uniqueId.equals(invitation.getClanId())) throw new IllegalArgumentException("Invitation belongs to another clan");
        invitations.add(invitation);
    }

    public ClanInvitation getPendingInvitation(UUID inviteeId) {
        for (int i = invitations.size() - 1; i >= 0; i--) {
            ClanInvitation invitation = invitations.get(i);
            if (invitation.getInviteeId().equals(inviteeId) && invitation.getStatus() == ClanInvitation.Status.PENDING) return invitation;
        }
        return null;
    }

    public void removeInvitation(ClanInvitation invitation) { invitations.remove(invitation); }

    public void setLeaderId(UUID leaderId) {
        Objects.requireNonNull(leaderId, "Clan leader UUID cannot be null");
        if (!members.containsKey(leaderId))
            throw new IllegalArgumentException("Clan leader must be a current member");
        this.leaderId = leaderId;
    }

    public void addMember(ClanMember member) {
        Objects.requireNonNull(member, "Clan member cannot be null");
        if (members.containsKey(member.getUniqueId()))
            throw new IllegalStateException("Player is already a member of this clan");
        members.put(member.getUniqueId(), member);
    }

    public ClanMember removeMember(UUID memberId) {
        Objects.requireNonNull(memberId, "Member UUID cannot be null");
        if (leaderId.equals(memberId))
            throw new IllegalStateException("The clan leader cannot be removed before leadership is transferred");
        return members.remove(memberId);
    }

    public ClanMember getMember(UUID memberId) { return members.get(memberId); }

    public void addAlly(UUID clanId) {
        Objects.requireNonNull(clanId, "Ally clan UUID cannot be null");
        if (uniqueId.equals(clanId))
            throw new IllegalArgumentException("A clan cannot be allied with itself");
        allies.add(clanId);
    }

    public void removeAlly(UUID clanId) { allies.remove(clanId); }

    public void setPvpEnabled(boolean enabled) { pvpEnabled = enabled; }

    public void applyPoints(UUID contributorId, double amount) {
        if (!Double.isFinite(amount))
            throw new IllegalArgumentException("Point change must be finite");
        ClanMember member = Objects.requireNonNull(members.get(contributorId), "Contributor is not a clan member");
        double newPoints = points + amount;
        if (!Double.isFinite(newPoints))
            throw new IllegalStateException("Clan point total overflow");
        points = newPoints;
        member.addContributedPoints(amount);
    }

    /** Removes the member's net point contribution and returns the amount removed. */
    public double removeMemberContribution(UUID memberId) {
        ClanMember member = Objects.requireNonNull(members.get(memberId), "Member is not in this clan");
        double contribution = member.getContributedPoints();
        double newPoints = points - contribution;
        if (!Double.isFinite(newPoints))
            throw new IllegalStateException("Clan point total overflow");
        points = newPoints;
        member.addContributedPoints(-contribution);
        return contribution;
    }

    public void recordKill() { kills = Math.addExact(kills, 1L); }
    public void recordDeath() { deaths = Math.addExact(deaths, 1L); }
    public void recordKothCapture() { kothCaptures = Math.addExact(kothCaptures, 1L); }

    /** Adds lifetime XP and current-level progress, returning the number of levels gained. */
    public int addExperience(long amount, long baseXp, long increasePerLevel) {
        if (amount <= 0L)
            return 0;
        if (baseXp <= 0L || increasePerLevel < 0L)
            throw new IllegalArgumentException("Invalid clan level progression settings");
        totalXp = Math.addExact(totalXp, amount);
        levelXp = Math.addExact(levelXp, amount);
        int gained = 0;
        while (levelXp >= xpRequiredForNextLevel(level, baseXp, increasePerLevel)) {
            levelXp -= xpRequiredForNextLevel(level, baseXp, increasePerLevel);
            level = Math.addExact(level, 1);
            gained++;
        }
        return gained;
    }

    /** Death penalties reduce only current-level progress; they never reduce level or lifetime XP. */
    public long removeLevelProgress(long amount) {
        if (amount <= 0L)
            return 0L;
        long removed = Math.min(levelXp, amount);
        levelXp -= removed;
        return removed;
    }

    public static long xpRequiredForNextLevel(int currentLevel, long baseXp, long increasePerLevel) {
        if (currentLevel < 1 || baseXp <= 0L || increasePerLevel < 0L)
            throw new IllegalArgumentException("Invalid clan level progression values");
        return Math.addExact(baseXp, Math.multiplyExact((long) currentLevel - 1L, increasePerLevel));
    }

    public void validateAggregate() {
        if (members.isEmpty() || !members.containsKey(leaderId))
            throw new IllegalStateException("Clan must contain its leader as a member");
        ClanMember leader = members.get(leaderId);
        if (!"leader".equalsIgnoreCase(leader.getRankId()))
            throw new IllegalStateException("Clan leader member must have the leader rank");
        if (allies.contains(uniqueId))
            throw new IllegalStateException("Clan cannot be allied with itself");
    }

    public Clan copy() {
        Clan copy = new Clan(uniqueId, name, tag, leaderId, createdAt, points, totalXp, levelXp, level,
                kills, deaths, kothCaptures, pvpEnabled);
        for (ClanMember member : members.values()) {
            copy.addMember(new ClanMember(member.getUniqueId(), member.getName(), member.getRankId(),
                    member.getJoinedAt(), member.getContributedPoints(), member.getKills(), member.getBestKillstreak()));
        }
        for (UUID ally : allies) copy.addAlly(ally);
        for (UUID request : outgoingAllianceRequests) copy.addOutgoingAllianceRequest(request);
        for (ClanInvitation invitation : invitations) {
            copy.addInvitation(new ClanInvitation(invitation.getId(), invitation.getClanId(), invitation.getInviterId(),
                    invitation.getInviterName(), invitation.getInviteeId(), invitation.getInviteeName(),
                    invitation.getCreatedAt(), invitation.getExpiresAt(), invitation.getStatus()));
        }
        return copy;
    }

    public List<ClanMember> getMembersInJoinOrder() {
        return Collections.unmodifiableList(new ArrayList<>(members.values()));
    }
}
