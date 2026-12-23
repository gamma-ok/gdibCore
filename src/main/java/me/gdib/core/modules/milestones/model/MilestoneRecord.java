package me.gdib.core.modules.milestones.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Mutable in-memory snapshot for one owner/category pair. Mutations are main-thread owned. */
public final class MilestoneRecord {
    private final MilestoneScope scope;
    private final UUID ownerId;
    private final String category;
    private long progress;
    /** Last authoritative source value, retained separately from post-reset progress. */
    private long sourceValue;
    /** Source value at the most recent full reset; future progress is measured from here. */
    private long sourceBaseline;
    private final Set<Integer> unlocked = new LinkedHashSet<>();
    private final Set<Integer> claimed = new LinkedHashSet<>();
    private final Map<Integer, Set<UUID>> eligible = new LinkedHashMap<>();
    private final Map<Integer, Set<UUID>> revoked = new LinkedHashMap<>();
    private final Map<Integer, Set<UUID>> memberClaims = new LinkedHashMap<>();

    public MilestoneRecord(MilestoneScope scope, UUID ownerId, String category) {
        this.scope = scope; this.ownerId = ownerId; this.category = category;
    }
    public MilestoneScope getScope() { return scope; }
    public UUID getOwnerId() { return ownerId; }
    public String getCategory() { return category; }
    public long getProgress() { return progress; }
    public long getSourceValue() { return sourceValue; }
    public long getSourceBaseline() { return sourceBaseline; }
    public void synchronizeSource(long value) {
        sourceValue = Math.max(0L, value);
        progress = Math.max(0L, sourceValue - sourceBaseline);
    }
    public void maximizeSource(long value) {
        sourceValue = Math.max(sourceValue, Math.max(0L, value));
        progress = Math.max(0L, sourceValue - sourceBaseline);
    }
    /** Clears milestone-only state while keeping source counters untouched and establishing a new baseline. */
    public void resetAll() {
        sourceBaseline = sourceValue;
        progress = 0L;
        unlocked.clear(); claimed.clear(); eligible.clear(); revoked.clear(); memberClaims.clear();
    }
    public Set<Integer> getUnlocked() { return Collections.unmodifiableSet(unlocked); }
    public Set<Integer> getClaimed() { return Collections.unmodifiableSet(claimed); }
    public boolean isUnlocked(int id) { return unlocked.contains(id); }
    public boolean isClaimed(int id) { return claimed.contains(id); }
    public boolean unlock(int id) { return unlocked.add(id); }
    public void markClaimed(int id) { claimed.add(id); }
    public Set<UUID> getEligible(int id) { return Collections.unmodifiableSet(eligible.getOrDefault(id, Collections.emptySet())); }
    public Set<UUID> getRevoked(int id) { return Collections.unmodifiableSet(revoked.getOrDefault(id, Collections.emptySet())); }
    public Set<UUID> getMemberClaims(int id) { return Collections.unmodifiableSet(memberClaims.getOrDefault(id, Collections.emptySet())); }
    public boolean isEligible(int id, UUID member) { return eligible.getOrDefault(id, Collections.emptySet()).contains(member) && !revoked.getOrDefault(id, Collections.emptySet()).contains(member); }
    public boolean hasMemberClaimed(int id, UUID member) { return memberClaims.getOrDefault(id, Collections.emptySet()).contains(member); }
    public void setEligible(int id, Set<UUID> members) { eligible.put(id, new LinkedHashSet<>(members)); }
    public void revokeMember(UUID member) {
        for (Map.Entry<Integer, Set<UUID>> entry : eligible.entrySet()) {
            if (entry.getValue().contains(member) && !hasMemberClaimed(entry.getKey(), member))
                revoked.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashSet<>()).add(member);
        }
    }
    public void markMemberClaimed(int id, UUID member) { memberClaims.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).add(member); }

    /** Resets reward claim history while preserving earned unlocks and clan eligibility. */
    public void resetClaimsFrom(int milestoneId) {
        claimed.removeIf(id -> id >= milestoneId);
        memberClaims.keySet().removeIf(id -> id >= milestoneId);
    }
    public Map<Integer, Set<UUID>> eligibleSnapshot() { return immutableCopy(eligible); }
    public Map<Integer, Set<UUID>> revokedSnapshot() { return immutableCopy(revoked); }
    public Map<Integer, Set<UUID>> claimsSnapshot() { return immutableCopy(memberClaims); }
    private static Map<Integer, Set<UUID>> immutableCopy(Map<Integer, Set<UUID>> source) {
        Map<Integer, Set<UUID>> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key, Collections.unmodifiableSet(new LinkedHashSet<>(value))));
        return Collections.unmodifiableMap(copy);
    }
    public void restore(long progress, long sourceValue, long sourceBaseline, Set<Integer> unlocked, Set<Integer> claimed, Map<Integer, Set<UUID>> eligible,
            Map<Integer, Set<UUID>> revoked, Map<Integer, Set<UUID>> claims) {
        this.sourceValue = Math.max(0L, sourceValue);
        this.sourceBaseline = Math.max(0L, sourceBaseline);
        this.progress = Math.max(0L, progress);
        this.unlocked.addAll(unlocked); this.claimed.addAll(claimed);
        eligible.forEach((k,v) -> this.eligible.put(k, new LinkedHashSet<>(v)));
        revoked.forEach((k,v) -> this.revoked.put(k, new LinkedHashSet<>(v)));
        claims.forEach((k,v) -> this.memberClaims.put(k, new LinkedHashSet<>(v)));
    }
}
