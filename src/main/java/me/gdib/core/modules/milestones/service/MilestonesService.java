package me.gdib.core.modules.milestones.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import me.gdib.core.modules.milestones.model.MilestoneRecord;
import me.gdib.core.modules.milestones.model.MilestoneScope;
import me.gdib.core.modules.milestones.storage.MilestonesRepository;

/**
 * Main-thread progression state; persistence is delegated to the shared storage
 * provider.
 */
public final class MilestonesService {
	public enum ClaimStatus {
		CLAIMABLE, NOT_UNLOCKED, ALREADY_CLAIMED, NOT_ELIGIBLE, REVOKED, PREVIOUS_REQUIRED
	}

	private final MilestonesRepository repository;
	private final Logger logger;
	private final Map<String, MilestoneRecord> records = new LinkedHashMap<>();
	private final Map<String, Map<Integer, Long>> requirements = new LinkedHashMap<>();
	private final Set<CompletableFuture<?>> pendingWrites = ConcurrentHashMap.newKeySet();
	private final Set<String> pendingRevocations = ConcurrentHashMap.newKeySet();
	private volatile boolean ready;
	private volatile boolean closed;

	public MilestonesService(MilestonesRepository repository, Logger logger) {
		this.repository = repository;
		this.logger = logger;
	}

	public CompletableFuture<Map<String, MilestoneRecord>> load() {
		return repository.loadAll();
	}

	public void completeLoad(Map<String, MilestoneRecord> loaded) {
		requireMainThread();
		if (closed)
			return;
		records.clear();
		records.putAll(loaded);
		ready = true;
		for (String pending : new ArrayList<>(pendingRevocations)) {
			String[] parts = pending.split("\\|", 2);
			if (parts.length == 2)
				revokeClanMember(UUID.fromString(parts[0]), UUID.fromString(parts[1]));
			pendingRevocations.remove(pending);
		}
	}

	public boolean isReady() {
		return ready && !closed;
	}

	public void registerCategory(String categoryKey, Map<Integer, Long> milestones) {
		requireMainThread();
		List<Map.Entry<Integer, Long>> ordered = new ArrayList<>(milestones.entrySet());
		ordered.sort(Map.Entry.comparingByKey());
		long previous = -1;
		Map<Integer, Long> validated = new LinkedHashMap<>();
		for (Map.Entry<Integer, Long> entry : ordered) {
			if (entry.getKey() <= 0 || entry.getValue() < 0 || entry.getValue() <= previous)
				throw new IllegalArgumentException(
						"Milestone IDs must be positive and requirements must strictly increase: " + categoryKey);
			validated.put(entry.getKey(), entry.getValue());
			previous = entry.getValue();
		}
		requirements.put(categoryKey, Collections.unmodifiableMap(validated));
	}

	public Map<Integer, Long> getRequirements(String categoryKey) {
		return requirements.getOrDefault(categoryKey, Collections.emptyMap());
	}

	public MilestoneRecord getRecord(MilestoneScope scope, UUID owner, String category) {
		if (!isReady() || scope == null || owner == null || category == null)
			return null;
		return records.computeIfAbsent(MilestonesRepository.key(scope, owner, category),
				ignored -> new MilestoneRecord(scope, owner, category));
	}

	/**
	 * Keeps the highest observed individual value (used by shared clan killstreak
	 * milestones).
	 */
	public List<Integer> maximizeProgress(MilestoneScope scope, UUID owner, String category, long value,
			Set<UUID> clanMembersAtUnlock) {
		requireReady();
		requireMainThread();
		MilestoneRecord record = getRecord(scope, owner, category);
		if (value <= record.getSourceValue())
			return Collections.emptyList();
		record.maximizeSource(value);
		List<Integer> unlockedNow = evaluateUnlocks(record, clanMembersAtUnlock);
		persist(record);
		return unlockedNow;
	}

	/**
	 * Synchronizes absolute progress from the owning module without duplicating its
	 * counter.
	 */
	public List<Integer> synchronizeProgress(MilestoneScope scope, UUID owner, String category, long value,
			Set<UUID> clanMembersAtUnlock) {
		requireReady();
		requireMainThread();
		MilestoneRecord record = getRecord(scope, owner, category);
		record.synchronizeSource(value);
		List<Integer> unlockedNow = evaluateUnlocks(record, clanMembersAtUnlock);
		persist(record);
		return unlockedNow;
	}

	private List<Integer> evaluateUnlocks(MilestoneRecord record, Set<UUID> clanMembers) {
		List<Integer> result = new ArrayList<>();
		String key = record.getScope().name().toLowerCase() + "-" + record.getCategory();
		for (Map.Entry<Integer, Long> milestone : getRequirements(key).entrySet()) {
			if (record.getProgress() >= milestone.getValue() && record.unlock(milestone.getKey())) {
				if (record.getScope() == MilestoneScope.CLAN)
					record.setEligible(milestone.getKey(), clanMembers == null ? Collections.emptySet() : clanMembers);
				result.add(milestone.getKey());
			}
		}
		return result;
	}

	public ClaimStatus checkClaim(MilestoneScope scope, UUID owner, String category, int milestoneId, UUID claimant,
			boolean requirePrevious) {
		requireReady();
		requireMainThread();
		MilestoneRecord record = getRecord(scope, owner, category);
		if (!record.isUnlocked(milestoneId))
			return ClaimStatus.NOT_UNLOCKED;
		if (scope == MilestoneScope.PLAYER) {
			if (record.isClaimed(milestoneId))
				return ClaimStatus.ALREADY_CLAIMED;
		} else {
			if (!record.isEligible(milestoneId, claimant))
				return record.getRevoked(milestoneId).contains(claimant) ? ClaimStatus.REVOKED
						: ClaimStatus.NOT_ELIGIBLE;
			if (record.hasMemberClaimed(milestoneId, claimant))
				return ClaimStatus.ALREADY_CLAIMED;
		}
		if (requirePrevious) {
			for (Integer previous : getRequirements(scope.name().toLowerCase() + "-" + category).keySet()) {
				if (previous >= milestoneId)
					break;
				if (scope == MilestoneScope.PLAYER) {
					if (!record.isClaimed(previous))
						return ClaimStatus.PREVIOUS_REQUIRED;
				} else {
					// Clan milestones are sequential per member, not globally. A member
					// must claim every earlier milestone for which they were eligible,
					// but milestones unlocked before they joined (or revoked after leaving)
					// must not block their future progression.
					if (record.isEligible(previous, claimant)
							&& !record.hasMemberClaimed(previous, claimant))
						return ClaimStatus.PREVIOUS_REQUIRED;
				}
			}
		}
		return ClaimStatus.CLAIMABLE;
	}

	/** Call only after reward delivery has completed successfully. */
	public CompletableFuture<Void> completeClaim(MilestoneScope scope, UUID owner, String category, int milestoneId,
			UUID claimant) {
		requireReady();
		requireMainThread();
		MilestoneRecord record = getRecord(scope, owner, category);
		if (scope == MilestoneScope.PLAYER)
			record.markClaimed(milestoneId);
		else
			record.markMemberClaimed(milestoneId, claimant);
		return persist(record);
	}

	/**
	 * Permanently revokes pending clan milestone eligibility when a member leaves.
	 */
	public void revokeClanMember(UUID clanId, UUID memberId) {
		requireMainThread();
		if (clanId == null || memberId == null)
			return;
		if (!isReady()) {
			pendingRevocations.add(clanId.toString() + "|" + memberId.toString());
			return;
		}
		for (MilestoneRecord record : records.values()) {
			if (record.getScope() == MilestoneScope.CLAN && record.getOwnerId().equals(clanId)) {
				record.revokeMember(memberId);
				persist(record);
			}
		}
	}

	/**
	 * Administrative reset clears claims from the selected milestone onward while
	 * preserving earned progress, unlocks and the original clan eligibility
	 * snapshot.
	 */
	public CompletableFuture<Void> resetClaimsFrom(MilestoneScope scope, UUID owner, String category, int milestoneId) {
		requireReady();
		requireMainThread();
		MilestoneRecord record = getRecord(scope, owner, category);
		record.resetClaimsFrom(milestoneId);
		return persist(record);
	}

	/**
	 * Full category reset; only milestone state is cleared, source-module data is
	 * preserved.
	 */
	public CompletableFuture<Void> resetCategory(MilestoneScope scope, UUID owner, String category) {
		return resetCategory(scope, owner, category, Collections.emptySet());
	}

	/**
	 * Full category reset. Clan milestones unlocked by the preserved source value
	 * become eligible to the clan members who belong to it at reset time.
	 */
	public CompletableFuture<Void> resetCategory(MilestoneScope scope, UUID owner, String category,
			Set<UUID> clanMembersAtReset) {
		requireReady();
		requireMainThread();
		MilestoneRecord record = getRecord(scope, owner, category);
		record.resetAll();
		// Re-evaluate using the authoritative source value. For clan scope, snapshot
		// the current membership so the reset does not create unlocked but unclaimable
		// milestones for everyone.
		Set<UUID> eligibleMembers = scope == MilestoneScope.CLAN && clanMembersAtReset != null
				? clanMembersAtReset : Collections.emptySet();
		evaluateUnlocks(record, eligibleMembers);
		return persist(record);
	}

	public CompletableFuture<Void> persist(MilestoneRecord record) {
		CompletableFuture<Void> future;
		try {
			future = repository.save(record);
		} catch (RuntimeException ex) {
			logger.warning("[Milestones] Could not queue persistence: " + ex.getMessage());
			return failed(ex);
		}
		pendingWrites.add(future);
		future.whenComplete((ignored, error) -> {
			pendingWrites.remove(future);
			if (error != null)
				logger.warning("[Milestones] Could not persist " + record.getScope() + " record " + record.getOwnerId()
						+ ": " + error.getMessage());
		});
		return future;
	}

	public CompletableFuture<Void> shutdown() {
		closed = true;
		CompletableFuture<?>[] writes = pendingWrites.toArray(new CompletableFuture<?>[0]);
		return CompletableFuture.allOf(writes);
	}

	private void requireReady() {
		if (!isReady())
			throw new IllegalStateException("Milestones data is not ready");
	}

	private static void requireMainThread() {
		if (!Bukkit.isPrimaryThread())
			throw new IllegalStateException("Milestones state must be accessed on the server thread");
	}

	private static CompletableFuture<Void> failed(Throwable error) {
		CompletableFuture<Void> result = new CompletableFuture<>();
		result.completeExceptionally(error);
		return result;
	}
}
