package me.gdib.core.modules.clans.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.modules.clans.config.ClanRanksConfig;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.model.ClanInvitation;
import me.gdib.core.modules.clans.model.ClanMember;
import me.gdib.core.modules.clans.model.ClanPermission;
import me.gdib.core.modules.clans.model.ClanRank;
import me.gdib.core.modules.clans.storage.ClanRepository;

/** Main-thread clan directory with asynchronous, snapshot-based persistence. */
public final class ClanService {
	private final ClanRepository repository;
	private final Logger logger;
	private final JavaPlugin plugin;
	private final ClanRanksConfig ranks;
	private final Map<UUID, Clan> clans = new LinkedHashMap<>();
	private final Map<String, UUID> clansByName = new LinkedHashMap<>();
	private final Map<UUID, UUID> clansByMember = new LinkedHashMap<>();
	private final Set<UUID> pendingClanWrites = new HashSet<>();
	private final Set<String> pendingNames = new HashSet<>();
	private final Set<UUID> pendingPlayers = new HashSet<>();
	private final List<PendingKothCapture> pendingKothCaptures = new ArrayList<>();
	private final Set<CompletableFuture<?>> pendingWrites = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final Set<java.util.function.BiConsumer<UUID, UUID>> memberRemovalListeners = new java.util.LinkedHashSet<>();
	private final Set<java.util.function.Consumer<Clan>> progressionListeners = new java.util.LinkedHashSet<>();
	private volatile boolean ready;
	private volatile boolean closed;
	private CompletableFuture<Map<UUID, Clan>> loadFuture;

	public ClanService(ClanRepository repository, Logger logger, JavaPlugin plugin, ClanRanksConfig ranks) {
		this.repository = java.util.Objects.requireNonNull(repository, "Clan repository cannot be null");
		this.logger = java.util.Objects.requireNonNull(logger, "Logger cannot be null");
		this.plugin = java.util.Objects.requireNonNull(plugin, "Plugin cannot be null");
		this.ranks = java.util.Objects.requireNonNull(ranks, "Ranks config cannot be null");
	}

	public synchronized CompletableFuture<Map<UUID, Clan>> load() {
		if (loadFuture != null)
			return loadFuture;
		if (closed)
			throw new IllegalStateException("Clan service is closed");
		loadFuture = repository.loadAll();
		return loadFuture;
	}

	public int completeLoad(Map<UUID, Clan> loaded) {
		requireMainThread();
		if (closed)
			return 0;
		clans.clear();
		clansByName.clear();
		clansByMember.clear();
		int accepted = 0;
		for (Clan clan : loaded.values()) {
			String normalizedName = normalizeName(clan.getName());
			if (clans.containsKey(clan.getUniqueId()) || clansByName.containsKey(normalizedName)) {
				logger.warning("[Clans] Skipping duplicate clan identity or name: " + clan.getName());
				continue;
			}
			boolean conflict = clan.getMembers().keySet().stream().anyMatch(clansByMember::containsKey);
			if (conflict) {
				logger.warning(
						"[Clans] Skipping clan with a player already assigned to another clan: " + clan.getName());
				continue;
			}
			clans.put(clan.getUniqueId(), clan);
			clansByName.put(normalizedName, clan.getUniqueId());
			for (UUID member : clan.getMembers().keySet())
				clansByMember.put(member, clan.getUniqueId());
			accepted++;
		}
		ready = true;
		flushQueuedKothCaptures();
		return accepted;
	}

	public boolean isReady() {
		return ready && !closed;
	}

	public Optional<Clan> getClan(UUID id) {
		return Optional.ofNullable(id == null ? null : clans.get(id));
	}

	public Optional<Clan> getClanByName(String name) {
		return name == null ? Optional.empty() : getClan(clansByName.get(normalizeName(name)));
	}

	public Optional<Clan> getClanByMember(UUID player) {
		return player == null ? Optional.empty() : getClan(clansByMember.get(player));
	}

	public List<Clan> getAllClans() {
		return Collections.unmodifiableList(new ArrayList<>(clans.values()));
	}

	public int getClanCount() {
		return clans.size();
	}

	public ClanRanksConfig getRanks() {
		return ranks;
	}

	/** Registers callbacks invoked after a member removal has been persisted. */
	public void addMemberRemovalListener(java.util.function.BiConsumer<UUID, UUID> listener) {
		if (listener != null) memberRemovalListeners.add(listener);
	}

	public void removeMemberRemovalListener(java.util.function.BiConsumer<UUID, UUID> listener) {
		memberRemovalListeners.remove(listener);
	}

	/** Registers callbacks after a clan PvP progression update is persisted. */
	public void addProgressionListener(java.util.function.Consumer<Clan> listener) {
		if (listener != null) progressionListeners.add(listener);
	}

	public void removeProgressionListener(java.util.function.Consumer<Clan> listener) {
		progressionListeners.remove(listener);
	}

	private void notifyProgression(Clan clan) {
		if (clan == null) return;
		for (java.util.function.Consumer<Clan> listener : new ArrayList<>(progressionListeners)) {
			try { listener.accept(clan); }
			catch (RuntimeException exception) { logger.warning("[Clans] Progression listener failed: " + exception.getMessage()); }
		}
	}

	private void notifyMemberRemoved(UUID clanId, UUID memberId) {
		for (java.util.function.BiConsumer<UUID, UUID> listener : new ArrayList<>(memberRemovalListeners)) {
			try { listener.accept(clanId, memberId); }
			catch (RuntimeException exception) { logger.warning("[Clans] Member-removal listener failed: " + exception.getMessage()); }
		}
	}

	public boolean isPlayerPending(UUID id) {
		return pendingPlayers.contains(id);
	}

	public boolean isClanPending(UUID id) {
		return pendingClanWrites.contains(id);
	}

	public CompletableFuture<Void> createClan(UUID playerId, String playerName, String name) {
		requireReady();
		requireMainThread();
		String normalized = normalizeName(name);
		if (clansByName.containsKey(normalized) || pendingNames.contains(normalized))
			throw new IllegalStateException("name-taken");
		if (clansByMember.containsKey(playerId) || pendingPlayers.contains(playerId))
			throw new IllegalStateException("already-in-clan");
		Clan clan = new Clan(UUID.randomUUID(), name, null, playerId, System.currentTimeMillis(), 0.0, 0L, 1, 0L,
				0L, 0L, false);
		clan.addMember(new ClanMember(playerId, playerName, ranks.getLeaderRank().getId(), System.currentTimeMillis(),
				0.0, 0L, 0L));
		pendingNames.add(normalized);
		pendingPlayers.add(playerId);
		pendingClanWrites.add(clan.getUniqueId());
		return persistNew(clan, normalized, playerId);
	}

	private CompletableFuture<Void> persistNew(Clan clan, String normalizedName, UUID playerId) {
		CompletableFuture<Void> result = new CompletableFuture<>();
		CompletableFuture<Void> write;
		try {
			write = repository.save(clan);
		} catch (RuntimeException exception) {
			pendingNames.remove(normalizedName);
			pendingPlayers.remove(playerId);
			pendingClanWrites.remove(clan.getUniqueId());
			throw exception;
		}
		pendingWrites.add(result);
		write.whenComplete((ignored, error) -> runSync(() -> {
			pendingNames.remove(normalizedName);
			pendingPlayers.remove(playerId);
			pendingClanWrites.remove(clan.getUniqueId());
			pendingWrites.remove(result);
			if (error != null) {
				result.completeExceptionally(error);
				return;
			}
			if (closed) {
				result.completeExceptionally(new IllegalStateException("clan-service-closed"));
				return;
			}
			clans.put(clan.getUniqueId(), clan);
			clansByName.put(normalizedName, clan.getUniqueId());
			clansByMember.put(playerId, clan.getUniqueId());
			result.complete(null);
		}, result));
		return result;
	}

	public CompletableFuture<Void> renameClan(UUID clanId, String name) {
		Clan current = requireClan(clanId);
		String normalized = normalizeName(name);
		UUID existing = clansByName.get(normalized);
		if ((existing != null && !existing.equals(clanId)) || pendingNames.contains(normalized))
			throw new IllegalStateException("name-taken");
		requireNoPending(clanId);
		String oldName = normalizeName(current.getName());
		Clan candidate = current.copy();
		candidate.setName(name);
		pendingNames.add(normalized);
		return persistReplacement(current, candidate, () -> {
			clansByName.remove(oldName);
			clansByName.put(normalized, clanId);
		}, normalized);
	}

	public CompletableFuture<Void> setTag(UUID clanId, String tag) {
		Clan current = requireClan(clanId);
		Clan candidate = current.copy();
		candidate.setTag(tag);
		return persistReplacement(current, candidate, null, null);
	}

	public CompletableFuture<Void> invite(UUID clanId, UUID inviterId, String inviterName, UUID inviteeId,
			String inviteeName, int timeoutSeconds) {
		Clan current = requireClan(clanId);
		requireNoPending(clanId);
		UUID inviteeClanId = clansByMember.get(inviteeId);
		if (inviteeClanId != null) {
			if (inviteeClanId.equals(clanId))
				throw new IllegalStateException("target-already-member");
			throw new IllegalStateException("target-already-in-clan");
		}
		if (pendingPlayers.contains(inviteeId))
			throw new IllegalStateException("target-already-in-clan");
		Clan candidate = current.copy();
		long now = System.currentTimeMillis();
		ClanInvitation previous = candidate.getPendingInvitation(inviteeId);
		if (previous != null) {
			if (now < previous.getExpiresAt())
				throw new IllegalStateException("already-pending");
			previous.setStatus(ClanInvitation.Status.EXPIRED);
		}
		candidate.addInvitation(new ClanInvitation(UUID.randomUUID(), clanId, inviterId, inviterName, inviteeId,
				inviteeName, now, Math.addExact(now, timeoutSeconds * 1000L), ClanInvitation.Status.PENDING));
		return persistReplacement(current, candidate, null, null);
	}

	/**
	 * Marks a specific pending invitation as expired once its deadline is reached.
	 */
	public CompletableFuture<Boolean> expireInvitation(UUID clanId, UUID invitationId) {
		requireReady();
		requireMainThread();
		Clan current = getClan(clanId).orElse(null);
		if (current == null)
			return CompletableFuture.completedFuture(false);
		requireNoPending(clanId);
		ClanInvitation currentInvitation = null;
		for (ClanInvitation invitation : current.getInvitations()) {
			if (invitation.getId().equals(invitationId)) {
				currentInvitation = invitation;
				break;
			}
		}
		if (currentInvitation == null || currentInvitation.getStatus() != ClanInvitation.Status.PENDING
				|| System.currentTimeMillis() < currentInvitation.getExpiresAt())
			return CompletableFuture.completedFuture(false);
		Clan candidate = current.copy();
		for (ClanInvitation invitation : candidate.getInvitations()) {
			if (invitation.getId().equals(invitationId)) {
				invitation.setStatus(ClanInvitation.Status.EXPIRED);
				break;
			}
		}
		return persistReplacement(current, candidate, null, null).thenApply(ignored -> Boolean.TRUE);
	}

	/**
	 * Declines an invitation addressed to a player, resolving by clan name or
	 * inviter name.
	 */
	public CompletableFuture<ClanInvitation> declineInvitation(UUID inviteeId, String clanOrInviterName) {
		requireReady();
		requireMainThread();
		Clan current = getClanByName(clanOrInviterName)
				.orElseGet(() -> findClanByPendingInviter(inviteeId, clanOrInviterName)
						.orElseThrow(() -> new IllegalStateException("no-pending")));
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		ClanInvitation invitation = candidate.getPendingInvitation(inviteeId);
		if (invitation == null)
			throw new IllegalStateException("no-pending");
		if (System.currentTimeMillis() >= invitation.getExpiresAt()) {
			invitation.setStatus(ClanInvitation.Status.EXPIRED);
			return persistReplacement(current, candidate, null, null).thenCompose(ignored -> failedResult("expired"));
		}
		invitation.setStatus(ClanInvitation.Status.CANCELLED);
		final ClanInvitation declined = invitation;
		return persistReplacement(current, candidate, null, null).thenApply(ignored -> declined);
	}

	private Optional<Clan> findClanByPendingInviter(UUID inviteeId, String inviterName) {
		if (inviterName == null || inviterName.trim().isEmpty())
			return Optional.empty();
		for (Clan clan : clans.values()) {
			ClanInvitation invitation = clan.getPendingInvitation(inviteeId);
			if (invitation != null && invitation.getInviterName().equalsIgnoreCase(inviterName.trim()))
				return Optional.of(clan);
		}
		return Optional.empty();
	}

	public CompletableFuture<Void> cancelInvitation(UUID clanId, UUID inviteeId) {
		Clan current = requireClan(clanId);
		Clan candidate = current.copy();
		ClanInvitation invitation = candidate.getPendingInvitation(inviteeId);
		if (invitation == null)
			throw new IllegalStateException("no-pending");
		invitation.setStatus(ClanInvitation.Status.CANCELLED);
		return persistReplacement(current, candidate, null, null);
	}

	public CompletableFuture<Void> acceptInvitation(UUID playerId, String playerName, String clanName, int maxMembers) {
		requireReady();
		requireMainThread();
		if (clansByMember.containsKey(playerId) || pendingPlayers.contains(playerId))
			throw new IllegalStateException("already-in-clan");
		Clan current = getClanByName(clanName).orElseGet(() -> findClanByPendingInviter(playerId, clanName)
				.orElseThrow(() -> new IllegalStateException("no-pending")));
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		ClanInvitation invitation = candidate.getPendingInvitation(playerId);
		if (invitation == null)
			throw new IllegalStateException("no-pending");
		if (System.currentTimeMillis() >= invitation.getExpiresAt()) {
			invitation.setStatus(ClanInvitation.Status.EXPIRED);
			return persistReplacement(current, candidate, null, null).thenCompose(v -> failed("expired"));
		}
		if (candidate.getMemberCount() >= current.getMaxMembers(maxMembers))
			throw new IllegalStateException("clan-full");
		invitation.setStatus(ClanInvitation.Status.ACCEPTED);
		candidate.addMember(new ClanMember(playerId, playerName, ranks.getDefaultRank().getId(),
				System.currentTimeMillis(), 0.0, 0L, 0L));
		pendingPlayers.add(playerId);
		CompletableFuture<Void> saved = persistReplacement(current, candidate,
				() -> clansByMember.put(playerId, current.getUniqueId()), null);
		return saved.whenComplete((v, error) -> {
			if (error != null)
				Bukkit.getScheduler().runTask(plugin, () -> pendingPlayers.remove(playerId));
			else
				pendingPlayers.remove(playerId);
		});
	}

	public CompletableFuture<Void> leave(UUID playerId, boolean removeContribution) {
		Clan current = requireClanByMember(playerId);
		requireNoPending(current.getUniqueId());
		if (current.getLeaderId().equals(playerId))
			throw new IllegalStateException("leader-transfer-required");
		Clan candidate = current.copy();
		if (removeContribution)
			candidate.removeMemberContribution(playerId);
		candidate.removeMember(playerId);
		return persistReplacement(current, candidate, () -> { clansByMember.remove(playerId); notifyMemberRemoved(current.getUniqueId(), playerId); }, null);
	}

	public CompletableFuture<Void> kick(UUID actorId, UUID targetId, boolean removeContribution) {
		if (actorId != null && actorId.equals(targetId))
			throw new IllegalStateException("cannot-target-self");
		Clan current = requireClanByMember(actorId);
		requireNoPending(current.getUniqueId());
		if (!current.getMembers().containsKey(targetId))
			throw new IllegalStateException("not-member");
		if (current.getLeaderId().equals(targetId))
			throw new IllegalStateException("cannot-target-higher-rank");
		ClanMember actor = current.getMember(actorId), target = current.getMember(targetId);
		requireCanTarget(actor, target);
		Clan candidate = current.copy();
		if (removeContribution)
			candidate.removeMemberContribution(targetId);
		candidate.removeMember(targetId);
		return persistReplacement(current, candidate, () -> { clansByMember.remove(targetId); notifyMemberRemoved(current.getUniqueId(), targetId); }, null);
	}

	public CompletableFuture<Void> changeRank(UUID actorId, UUID targetId, boolean promote) {
		Clan current = requireClanByMember(actorId);
		requireNoPending(current.getUniqueId());
		ClanMember actor = current.getMember(actorId), target = current.getMember(targetId);
		if (target == null)
			throw new IllegalStateException("not-member");
		requireCanTarget(actor, target);
		ClanPermission permission = promote ? ClanPermission.PROMOTE : ClanPermission.DEMOTE;
		if (!hasPermission(actor, permission))
			throw new IllegalStateException("no-rank-permission");
		List<ClanRank> ordered = new ArrayList<>(ranks.getRanks().values());
		ordered.sort(Comparator.comparingInt(ClanRank::getLadderPosition));
		int index = -1;
		for (int i = 0; i < ordered.size(); i++)
			if (ordered.get(i).getId().equals(target.getRankId()))
				index = i;
		int next = promote ? index + 1 : index - 1;
		if (index < 0 || next < 0 || next >= ordered.size())
			throw new IllegalStateException(promote ? "cannot-promote" : "cannot-demote");
		ClanRank destination = ordered.get(next);
		if (destination.getLadderPosition() >= getRank(actor).getLadderPosition())
			throw new IllegalStateException(promote ? "cannot-promote" : "cannot-target-higher-rank");
		Clan candidate = current.copy();
		candidate.getMember(targetId).setRankId(destination.getId());
		return persistReplacement(current, candidate, null, null);
	}

	public CompletableFuture<Void> disband(UUID actorId) {
		requireReady();
		requireMainThread();
		Clan clan = requireClanByMember(actorId);
		if (!clan.getLeaderId().equals(actorId))
			throw new IllegalStateException("no-rank-permission");
		requireNoPending(clan.getUniqueId());

		List<Clan> affected = new ArrayList<>();
		List<Clan> replacements = new ArrayList<>();
		for (Clan other : clans.values()) {
			if (other.getUniqueId().equals(clan.getUniqueId()))
				continue;
			boolean linked = other.getAllies().contains(clan.getUniqueId())
					|| other.getOutgoingAllianceRequests().contains(clan.getUniqueId());
			if (!linked)
				continue;
			requireNoPending(other.getUniqueId());
			Clan copy = other.copy();
			copy.removeAlly(clan.getUniqueId());
			copy.removeOutgoingAllianceRequest(clan.getUniqueId());
			affected.add(other);
			replacements.add(copy);
		}

		pendingClanWrites.add(clan.getUniqueId());
		for (Clan other : affected)
			pendingClanWrites.add(other.getUniqueId());
		CompletableFuture<Void> result = new CompletableFuture<>();
		pendingWrites.add(result);
		CompletableFuture<?>[] saves = new CompletableFuture<?>[replacements.size() + 1];
		try {
			for (int i = 0; i < replacements.size(); i++)
				saves[i] = repository.save(replacements.get(i));
			saves[saves.length - 1] = CompletableFuture.completedFuture(null);
		} catch (RuntimeException exception) {
			pendingClanWrites.remove(clan.getUniqueId());
			for (Clan other : affected)
				pendingClanWrites.remove(other.getUniqueId());
			pendingWrites.remove(result);
			throw exception;
		}
		CompletableFuture.allOf(saves).thenCompose(ignored -> repository.delete(clan.getUniqueId()))
				.whenComplete((ignored, error) -> runSync(() -> {
					pendingClanWrites.remove(clan.getUniqueId());
					for (Clan other : affected)
						pendingClanWrites.remove(other.getUniqueId());
					pendingWrites.remove(result);
					if (error != null) {
						result.completeExceptionally(error);
						return;
					}
					if (closed) {
						result.completeExceptionally(new IllegalStateException("clan-service-closed"));
						return;
					}
					clans.remove(clan.getUniqueId());
					clansByName.remove(normalizeName(clan.getName()));
					for (UUID memberId : clan.getMembers().keySet()) {
						clansByMember.remove(memberId);
						notifyMemberRemoved(clan.getUniqueId(), memberId);
					}
					for (Clan replacement : replacements)
						clans.put(replacement.getUniqueId(), replacement);
					result.complete(null);
				}, result));
		return result;
	}

	public CompletableFuture<Void> transferLeader(UUID actorId, UUID targetId) {
		Clan current = requireClanByMember(actorId);
		requireNoPending(current.getUniqueId());
		if (!current.getLeaderId().equals(actorId))
			throw new IllegalStateException("no-rank-permission");
		if (actorId.equals(targetId))
			throw new IllegalStateException("cannot-target-self");
		ClanMember target = current.getMember(targetId);
		if (target == null)
			throw new IllegalStateException("not-member");
		Clan candidate = current.copy();
		candidate.getMember(actorId)
				.setRankId(ranks.getRank("coleader") == null ? ranks.getDefaultRank().getId() : "coleader");
		candidate.getMember(targetId).setRankId(ranks.getLeaderRank().getId());
		candidate.setLeaderId(targetId);
		return persistReplacement(current, candidate, null, null);
	}

	public Optional<ClanInvitation> findPendingInvitation(UUID clanId, String inviteeName) {
		Clan clan = requireClan(clanId);
		for (int i = clan.getInvitations().size() - 1; i >= 0; i--) {
			ClanInvitation invitation = clan.getInvitations().get(i);
			if (invitation.getStatus() == ClanInvitation.Status.PENDING
					&& invitation.getInviteeName().equalsIgnoreCase(inviteeName))
				return Optional.of(invitation);
		}
		return Optional.empty();
	}

	private void flushQueuedKothCaptures() {
		if (!ready || closed || pendingKothCaptures.isEmpty()) return;
		List<PendingKothCapture> queued = new ArrayList<>(pendingKothCaptures);
		pendingKothCaptures.clear();
		applyQueuedKothCaptures(queued, 0);
	}

	private void applyQueuedKothCaptures(List<PendingKothCapture> queued, int index) {
		if (index >= queued.size() || closed) return;
		PendingKothCapture pending = queued.get(index);
		try {
			recordKothCapture(pending.playerId, pending.points, pending.xp, pending.baseXp, pending.increasePerLevel)
					.whenComplete((ignored, error) -> {
					if (closed) return;
					try { Bukkit.getScheduler().runTask(plugin, () -> {
						if (error != null) logger.warning("[Clans] Could not apply queued KoTH capture: " + error.getMessage());
						applyQueuedKothCaptures(queued, index + 1);
					}); } catch (RuntimeException ignoredScheduling) { logger.warning("[Clans] Could not resume queued KoTH captures after shutdown."); }
				});
		} catch (RuntimeException exception) {
			logger.warning("[Clans] Could not apply queued KoTH capture: " + exception.getMessage());
			Bukkit.getScheduler().runTask(plugin, () -> applyQueuedKothCaptures(queued, index + 1));
		}
	}

	/** Records a KOTH capture for the capturing player's clan. */
	public CompletableFuture<Integer> recordKothCapture(UUID playerId, double points, long xp, long baseXp,
			long increasePerLevel) {
		requireMainThread();
		if (closed) throw new IllegalStateException("Clan service is closed");
		if (!ready) { pendingKothCaptures.add(new PendingKothCapture(playerId, points, xp, baseXp, increasePerLevel)); return CompletableFuture.completedFuture(0); }
		Clan current = getClanByMember(playerId).orElse(null);
		if (current != null && pendingClanWrites.contains(current.getUniqueId())) { pendingKothCaptures.add(new PendingKothCapture(playerId, points, xp, baseXp, increasePerLevel)); return CompletableFuture.completedFuture(0); }
		if (current == null)
			return CompletableFuture.completedFuture(0);
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		candidate.recordKothCapture();
		if (points > 0.0)
			candidate.applyPoints(playerId, points);
		int levels = candidate.addExperience(xp, baseXp, increasePerLevel);
		return persistReplacement(current, candidate, null, null).thenApply(ignored -> {
			notifyProgression(candidate);
			return levels;
		});
	}

	/**
	 * Records a PvP kill and applies clan points/XP to the killer clan and death
	 * penalties to the victim clan.
	 */
	public CompletableFuture<Integer> recordPvPKill(UUID killerId, UUID victimId, double killPoints, double deathPoints,
			long killXp, long deathXp, long baseXp, long increasePerLevel, long currentKillstreak) {
		requireReady();
		requireMainThread();
		Clan killerClan = getClanByMember(killerId).orElse(null);
		Clan victimClan = getClanByMember(victimId).orElse(null);
		if (killerClan == null && victimClan == null)
			return CompletableFuture.completedFuture(0);
		if (killerClan != null && victimClan != null && killerClan.getUniqueId().equals(victimClan.getUniqueId()))
			return CompletableFuture.completedFuture(0);
		if (killerClan != null)
			requireNoPending(killerClan.getUniqueId());
		if (victimClan != null)
			requireNoPending(victimClan.getUniqueId());

		Clan killerCopy = killerClan == null ? null : killerClan.copy();
		Clan victimCopy = victimClan == null ? null : victimClan.copy();
		int levelsGained = 0;
		if (killerCopy != null) {
			killerCopy.recordKill();
			ClanMember killer = killerCopy.getMember(killerId);
			killer.recordKill(currentKillstreak);
			if (killPoints > 0.0)
				killerCopy.applyPoints(killerId, killPoints);
			levelsGained = killerCopy.addExperience(killXp, baseXp, increasePerLevel);
		}
		if (victimCopy != null) {
			victimCopy.recordDeath();
			if (deathPoints > 0.0)
				victimCopy.applyPoints(victimId, -deathPoints);
			victimCopy.removeLevelProgress(deathXp);
		}

		if (killerCopy != null && victimCopy != null) {
			CompletableFuture<Void> saved = persistPair(killerClan, killerCopy, victimClan, victimCopy);
			final int gained = levelsGained;
			return saved.thenApply(ignored -> { notifyProgression(killerCopy); return gained; });
		}
		Clan original = killerClan != null ? killerClan : victimClan;
		Clan candidate = killerCopy != null ? killerCopy : victimCopy;
		final int gained = levelsGained;
		return persistReplacement(original, candidate, null, null).thenApply(ignored -> {
			if (killerCopy != null) notifyProgression(killerCopy);
			return gained;
		});
	}

	public CompletableFuture<Void> requestAlliance(UUID actorId, String targetClanName, int maxAllies) {
		Clan source = requireClanByMember(actorId);
		requireNoPending(source.getUniqueId());
		if (!canManage(actorId, ClanPermission.ALLY))
			throw new IllegalStateException("no-rank-permission");
		Clan target = getClanByName(targetClanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		if (source.getUniqueId().equals(target.getUniqueId()))
			throw new IllegalStateException("cannot-ally-self");
		requireNoPending(target.getUniqueId());
		if (source.getAllies().contains(target.getUniqueId()))
			throw new IllegalStateException("already-allied");
		if (source.getAllies().size() >= maxAllies)
			throw new IllegalStateException("max-allies");
		if (source.getOutgoingAllianceRequests().contains(target.getUniqueId()))
			throw new IllegalStateException("alliance-request-pending");
		if (target.getOutgoingAllianceRequests().contains(source.getUniqueId()))
			throw new IllegalStateException("incoming-alliance-request");
		Clan candidate = source.copy();
		candidate.addOutgoingAllianceRequest(target.getUniqueId(), System.currentTimeMillis());
		return persistReplacement(source, candidate, null, null);
	}

	public CompletableFuture<Void> acceptAlliance(UUID actorId, String sourceClanName, int maxAllies) {
		Clan recipient = requireClanByMember(actorId);
		if (!canManage(actorId, ClanPermission.ALLY))
			throw new IllegalStateException("no-rank-permission");
		Clan source = getClanByName(sourceClanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		if (source.getUniqueId().equals(recipient.getUniqueId()))
			throw new IllegalStateException("cannot-ally-self");
		requireNoPending(source.getUniqueId());
		requireNoPending(recipient.getUniqueId());
		if (!source.getOutgoingAllianceRequests().contains(recipient.getUniqueId()))
			throw new IllegalStateException("no-alliance-request");
		if (source.getAllies().size() >= maxAllies || recipient.getAllies().size() >= maxAllies)
			throw new IllegalStateException("max-allies");
		Clan sourceCopy = source.copy();
		Clan recipientCopy = recipient.copy();
		sourceCopy.removeOutgoingAllianceRequest(recipient.getUniqueId());
		sourceCopy.addAlly(recipient.getUniqueId());
		recipientCopy.addAlly(source.getUniqueId());
		return persistPair(source, sourceCopy, recipient, recipientCopy);
	}

	public CompletableFuture<Void> denyAlliance(UUID actorId, String sourceClanName) {
		Clan recipient = requireClanByMember(actorId);
		if (!canManage(actorId, ClanPermission.ALLY))
			throw new IllegalStateException("no-rank-permission");
		Clan source = getClanByName(sourceClanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(source.getUniqueId());
		requireNoPending(recipient.getUniqueId());
		if (!source.getOutgoingAllianceRequests().contains(recipient.getUniqueId()))
			throw new IllegalStateException("no-alliance-request");
		Clan candidate = source.copy();
		candidate.removeOutgoingAllianceRequest(recipient.getUniqueId());
		return persistReplacement(source, candidate, null, null);
	}

	public CompletableFuture<Void> cancelAllianceRequest(UUID actorId, String targetClanName) {
		Clan source = requireClanByMember(actorId);
		if (!canManage(actorId, ClanPermission.ALLY))
			throw new IllegalStateException("no-rank-permission");
		Clan target = getClanByName(targetClanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(source.getUniqueId());
		requireNoPending(target.getUniqueId());
		if (!source.getOutgoingAllianceRequests().contains(target.getUniqueId()))
			throw new IllegalStateException("no-alliance-request");
		Clan candidate = source.copy();
		candidate.removeOutgoingAllianceRequest(target.getUniqueId());
		return persistReplacement(source, candidate, null, null);
	}

	public CompletableFuture<Void> setPvpEnabled(UUID actorId, boolean enabled) {
		Clan current = requireClanByMember(actorId);
		if (!canManage(actorId, ClanPermission.PVP))
			throw new IllegalStateException("no-rank-permission");
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		candidate.setPvpEnabled(enabled);
		return persistReplacement(current, candidate, null, null);
	}

	public CompletableFuture<Void> breakAlliance(UUID actorId, String targetClanName) {
		Clan source = requireClanByMember(actorId);
		if (!canManage(actorId, ClanPermission.BREAKALLY))
			throw new IllegalStateException("no-rank-permission");
		Clan target = getClanByName(targetClanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(source.getUniqueId());
		requireNoPending(target.getUniqueId());
		if (!source.getAllies().contains(target.getUniqueId()))
			throw new IllegalStateException("not-allied");
		Clan sourceCopy = source.copy();
		Clan targetCopy = target.copy();
		sourceCopy.removeAlly(target.getUniqueId());
		targetCopy.removeAlly(source.getUniqueId());
		return persistPair(source, sourceCopy, target, targetCopy);
	}

	// Administrative operations intentionally bypass clan-rank permissions and
	// member limits.
	public CompletableFuture<Void> adminDeleteClan(String clanName) {
		requireReady();
		requireMainThread();
		Clan clan = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(clan.getUniqueId());
		List<Clan> affected = new ArrayList<>();
		List<Clan> replacements = new ArrayList<>();
		for (Clan other : clans.values()) {
			if (other.getUniqueId().equals(clan.getUniqueId()))
				continue;
			boolean linked = other.getAllies().contains(clan.getUniqueId())
					|| other.getOutgoingAllianceRequests().contains(clan.getUniqueId());
			if (!linked)
				continue;
			requireNoPending(other.getUniqueId());
			Clan copy = other.copy();
			copy.removeAlly(clan.getUniqueId());
			copy.removeOutgoingAllianceRequest(clan.getUniqueId());
			affected.add(other);
			replacements.add(copy);
		}
		pendingClanWrites.add(clan.getUniqueId());
		for (Clan other : affected)
			pendingClanWrites.add(other.getUniqueId());
		CompletableFuture<Void> result = new CompletableFuture<>();
		pendingWrites.add(result);
		CompletableFuture<?>[] saves = new CompletableFuture<?>[replacements.size() + 1];
		try {
			for (int i = 0; i < replacements.size(); i++)
				saves[i] = repository.save(replacements.get(i));
			saves[saves.length - 1] = CompletableFuture.completedFuture(null);
		} catch (RuntimeException exception) {
			pendingClanWrites.remove(clan.getUniqueId());
			for (Clan other : affected)
				pendingClanWrites.remove(other.getUniqueId());
			pendingWrites.remove(result);
			throw exception;
		}
		CompletableFuture.allOf(saves).thenCompose(ignored -> repository.delete(clan.getUniqueId()))
				.whenComplete((ignored, error) -> runSync(() -> {
					pendingClanWrites.remove(clan.getUniqueId());
					for (Clan other : affected)
						pendingClanWrites.remove(other.getUniqueId());
					pendingWrites.remove(result);
					if (error != null) {
						result.completeExceptionally(error);
						return;
					}
					if (closed) {
						result.completeExceptionally(new IllegalStateException("clan-service-closed"));
						return;
					}
					clans.remove(clan.getUniqueId());
					clansByName.remove(normalizeName(clan.getName()));
					for (UUID member : clan.getMembers().keySet()) {
						clansByMember.remove(member);
						notifyMemberRemoved(clan.getUniqueId(), member);
					}
					for (Clan replacement : replacements)
						clans.put(replacement.getUniqueId(), replacement);
					result.complete(null);
				}, result));
		return result;
	}

	public CompletableFuture<Void> setMaxMembers(UUID clanId, int maxMembers) {
		requireReady();
		requireMainThread();
		Clan current = getClan(clanId).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		if (maxMembers < current.getMemberCount())
			throw new IllegalStateException("member-capacity-below-current");
		Clan candidate = current.copy();
		candidate.setMaxMembers(maxMembers);
		return persistReplacement(current, candidate, null, null);
	}

	public CompletableFuture<Void> adminAddMember(String clanName, UUID playerId, String playerName) {
		requireReady();
		requireMainThread();
		Clan current = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		if (clansByMember.containsKey(playerId) || pendingPlayers.contains(playerId))
			throw new IllegalStateException("target-already-in-clan");
		Clan candidate = current.copy();
		candidate.addMember(new ClanMember(playerId, playerName, ranks.getDefaultRank().getId(),
				System.currentTimeMillis(), 0.0, 0L, 0L));
		pendingPlayers.add(playerId);
		try {
			return persistReplacement(current, candidate, () -> clansByMember.put(playerId, current.getUniqueId()),
					null).whenComplete((ignored, error) -> pendingPlayers.remove(playerId));
		} catch (RuntimeException exception) {
			pendingPlayers.remove(playerId);
			throw exception;
		}
	}

	public CompletableFuture<Void> adminKickMember(String clanName, UUID playerId, boolean removeContribution) {
		requireReady();
		requireMainThread();
		Clan current = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		ClanMember target = current.getMember(playerId);
		if (target == null)
			throw new IllegalStateException("not-member");
		if (current.getLeaderId().equals(playerId))
			throw new IllegalStateException("cannot-kick-leader");
		Clan candidate = current.copy();
		if (removeContribution)
			candidate.removeMemberContribution(playerId);
		candidate.removeMember(playerId);
		return persistReplacement(current, candidate, () -> { clansByMember.remove(playerId); notifyMemberRemoved(current.getUniqueId(), playerId); }, null);
	}

	public CompletableFuture<Void> adminSetRank(String clanName, UUID playerId, String rankId) {
		requireReady();
		requireMainThread();
		ClanRank destination = ranks.getRank(rankId);
		if (destination == null)
			throw new IllegalStateException("invalid-rank");
		Clan current = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		ClanMember target = current.getMember(playerId);
		if (target == null)
			throw new IllegalStateException("not-member");
		Clan candidate = current.copy();
		if (destination.getId().equals(ranks.getLeaderRank().getId())) {
			UUID oldLeader = candidate.getLeaderId();
			if (!oldLeader.equals(playerId)) {
				ClanRank formerLeaderRank = ranks.getRank("coleader");
				candidate.getMember(oldLeader).setRankId(
						formerLeaderRank == null ? ranks.getDefaultRank().getId() : formerLeaderRank.getId());
				candidate.getMember(playerId).setRankId(ranks.getLeaderRank().getId());
				candidate.setLeaderId(playerId);
			}
		} else {
			if (candidate.getLeaderId().equals(playerId))
				throw new IllegalStateException("leader-rank-required");
			candidate.getMember(playerId).setRankId(destination.getId());
		}
		return persistReplacement(current, candidate, null, null);
	}

	public CompletableFuture<Void> adminForceAlliance(String firstName, String secondName) {
		requireReady();
		requireMainThread();
		Clan first = getClanByName(firstName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		Clan second = getClanByName(secondName).orElseThrow(() -> new IllegalStateException("target-clan-not-found"));
		if (first.getUniqueId().equals(second.getUniqueId()))
			throw new IllegalStateException("cannot-ally-self");
		requireNoPending(first.getUniqueId());
		requireNoPending(second.getUniqueId());
		if (first.getAllies().contains(second.getUniqueId()))
			throw new IllegalStateException("already-allied");
		Clan firstCopy = first.copy();
		Clan secondCopy = second.copy();
		firstCopy.removeOutgoingAllianceRequest(second.getUniqueId());
		secondCopy.removeOutgoingAllianceRequest(first.getUniqueId());
		firstCopy.addAlly(second.getUniqueId());
		secondCopy.addAlly(first.getUniqueId());
		return persistPair(first, firstCopy, second, secondCopy);
	}

	public CompletableFuture<Void> adminBreakAlliance(String firstName, String secondName) {
		requireReady();
		requireMainThread();
		Clan first = getClanByName(firstName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		Clan second = getClanByName(secondName).orElseThrow(() -> new IllegalStateException("target-clan-not-found"));
		if (first.getUniqueId().equals(second.getUniqueId()))
			throw new IllegalStateException("cannot-ally-self");
		requireNoPending(first.getUniqueId());
		requireNoPending(second.getUniqueId());
		boolean related = first.getAllies().contains(second.getUniqueId())
				|| second.getAllies().contains(first.getUniqueId())
				|| first.getOutgoingAllianceRequests().contains(second.getUniqueId())
				|| second.getOutgoingAllianceRequests().contains(first.getUniqueId());
		if (!related)
			throw new IllegalStateException("not-allied");
		Clan firstCopy = first.copy();
		Clan secondCopy = second.copy();
		firstCopy.removeAlly(second.getUniqueId());
		secondCopy.removeAlly(first.getUniqueId());
		firstCopy.removeOutgoingAllianceRequest(second.getUniqueId());
		secondCopy.removeOutgoingAllianceRequest(first.getUniqueId());
		return persistPair(first, firstCopy, second, secondCopy);
	}

	public CompletableFuture<Boolean> adminTogglePvp(String clanName) {
		requireReady();
		requireMainThread();
		Clan current = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		candidate.setPvpEnabled(!current.isPvpEnabled());
		boolean enabled = candidate.isPvpEnabled();
		return persistReplacement(current, candidate, null, null).thenApply(ignored -> enabled);
	}

	public CompletableFuture<Void> adminUpdateStatistic(String clanName, String statistic, String action,
			double amount) {
		requireReady();
		requireMainThread();
		Clan current = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		candidate.updateStatistic(statistic, action, amount);
		return persistReplacement(current, candidate, null, null).thenRun(() -> notifyProgression(candidate));
	}

	public CompletableFuture<Void> adminResetStatistics(String clanName, String statistic) {
		requireReady();
		requireMainThread();
		Clan current = getClanByName(clanName).orElseThrow(() -> new IllegalStateException("clan-not-found"));
		requireNoPending(current.getUniqueId());
		Clan candidate = current.copy();
		if (statistic == null)
			candidate.resetStatistics();
		else
			candidate.resetStatistic(statistic);
		return persistReplacement(current, candidate, null, null).thenRun(() -> notifyProgression(candidate));
	}

	private CompletableFuture<Void> persistPair(Clan first, Clan firstCopy, Clan second, Clan secondCopy) {
		requireNoPending(first.getUniqueId());
		requireNoPending(second.getUniqueId());
		pendingClanWrites.add(first.getUniqueId());
		pendingClanWrites.add(second.getUniqueId());
		CompletableFuture<Void> result = new CompletableFuture<>();
		pendingWrites.add(result);
		CompletableFuture<Void> writes;
		try {
			writes = CompletableFuture.allOf(repository.save(firstCopy), repository.save(secondCopy));
		} catch (RuntimeException ex) {
			pendingClanWrites.remove(first.getUniqueId());
			pendingClanWrites.remove(second.getUniqueId());
			pendingWrites.remove(result);
			flushQueuedKothCaptures();
			throw ex;
		}
		writes.whenComplete((ignored, error) -> runSync(() -> {
			pendingClanWrites.remove(first.getUniqueId());
			pendingClanWrites.remove(second.getUniqueId());
			pendingWrites.remove(result);
			if (error != null) {
				result.completeExceptionally(error);
				flushQueuedKothCaptures();
				return;
			}
			if (closed) {
				result.completeExceptionally(new IllegalStateException("clan-service-closed"));
				return;
			}
			clans.put(firstCopy.getUniqueId(), firstCopy);
			clans.put(secondCopy.getUniqueId(), secondCopy);
			result.complete(null);
			flushQueuedKothCaptures();
		}, result));
		return result;
	}

	private CompletableFuture<Void> persistReplacement(Clan original, Clan candidate, Runnable afterCommit,
			String reservedName) {
		UUID id = original.getUniqueId();
		requireNoPending(id);
		pendingClanWrites.add(id);
		CompletableFuture<Void> result = new CompletableFuture<>();
		CompletableFuture<Void> write;
		try {
			write = repository.save(candidate);
		} catch (RuntimeException exception) {
			pendingClanWrites.remove(id);
			if (reservedName != null)
				pendingNames.remove(reservedName);
			throw exception;
		}
		pendingWrites.add(result);
		write.whenComplete((ignored, error) -> runSync(() -> {
			pendingClanWrites.remove(id);
			if (reservedName != null)
				pendingNames.remove(reservedName);
			pendingWrites.remove(result);
			if (error != null) {
				result.completeExceptionally(error);
				flushQueuedKothCaptures();
				return;
			}
			if (closed) {
				result.completeExceptionally(new IllegalStateException("clan-service-closed"));
				return;
			}
			clans.put(id, candidate);
			if (afterCommit != null)
				afterCommit.run();
			result.complete(null);
			flushQueuedKothCaptures();
		}, result));
		return result;
	}

	private void runSync(Runnable task, CompletableFuture<?> result) {
		try {
			Bukkit.getScheduler().runTask(plugin, task);
		} catch (RuntimeException exception) {
			result.completeExceptionally(exception);
		}
	}

	private CompletableFuture<Void> failed(String reason) {
		CompletableFuture<Void> f = new CompletableFuture<>();
		f.completeExceptionally(new IllegalStateException(reason));
		return f;
	}

	private <T> CompletableFuture<T> failedResult(String reason) {
		CompletableFuture<T> f = new CompletableFuture<>();
		f.completeExceptionally(new IllegalStateException(reason));
		return f;
	}

	private void requireMainThread() {
		if (!Bukkit.isPrimaryThread())
			throw new IllegalStateException("Clan mutations must start on the primary thread");
	}

	private void requireReady() {
		if (!isReady())
			throw new IllegalStateException("clan-loading");
	}

	private Clan requireClan(UUID id) {
		requireReady();
		Clan clan = clans.get(id);
		if (clan == null)
			throw new IllegalStateException("clan-not-found");
		return clan;
	}

	private Clan requireClanByMember(UUID id) {
		requireReady();
		Clan clan = getClanByMember(id).orElseThrow(() -> new IllegalStateException("no-clan"));
		return clan;
	}

	private void requireNoPending(UUID id) {
		if (pendingClanWrites.contains(id))
			throw new IllegalStateException("clan-loading");
	}

	private String normalizeName(String name) {
		return name.trim().toLowerCase(Locale.ROOT);
	}

	private ClanRank getRank(ClanMember member) {
		return ranks.getRank(member.getRankId());
	}

	private boolean hasPermission(ClanMember member, ClanPermission permission) {
		ClanRank rank = getRank(member);
		return rank != null && rank.hasPermission(permission);
	}

	private void requireCanTarget(ClanMember actor, ClanMember target) {
		ClanRank actorRank = getRank(actor), targetRank = getRank(target);
		if (actorRank == null || targetRank == null || actorRank.getLadderPosition() <= targetRank.getLadderPosition())
			throw new IllegalStateException("cannot-target-higher-rank");
	}

	public boolean canManage(UUID actorId, ClanPermission permission) {
		Clan clan = getClanByMember(actorId).orElse(null);
		return clan != null && hasPermission(clan.getMember(actorId), permission);
	}

	public boolean canTarget(UUID actorId, UUID targetId) {
		Clan clan = getClanByMember(actorId).orElse(null);
		if (clan == null)
			return false;
		ClanMember actor = clan.getMember(actorId), target = clan.getMember(targetId);
		if (actor == null || target == null)
			return false;
		ClanRank a = getRank(actor), t = getRank(target);
		return a != null && t != null && a.getLadderPosition() > t.getLadderPosition();
	}

	public boolean isNameValid(String name, int min, int max) {
		return name != null && name.matches("[A-Za-z0-9]+") && name.length() >= min && name.length() <= max;
	}

	public boolean isTagValid(String tag, int min, int max, List<String> denied) {
		if (tag == null || tag.trim().isEmpty())
			return false;
		String lower = tag.toLowerCase(Locale.ROOT);
		for (String code : denied)
			if (lower.contains(code))
				return false;
		String visible = tag.replaceAll("(?i)&[0-9A-FK-OR]", "");
		return visible.length() >= min && visible.length() <= max;
	}

	public CompletableFuture<Void> shutdown() {
		closed = true;
		ready = false;
		List<CompletableFuture<?>> pending = new ArrayList<>(pendingWrites);
		if (loadFuture != null)
			pending.add(loadFuture);
		return CompletableFuture.allOf(pending.toArray(new CompletableFuture<?>[0])).handle((r, e) -> null);
	}
	private static final class PendingKothCapture {
		private final UUID playerId; private final double points; private final long xp, baseXp, increasePerLevel;
		private PendingKothCapture(UUID playerId, double points, long xp, long baseXp, long increasePerLevel) { this.playerId=playerId; this.points=points; this.xp=xp; this.baseXp=baseXp; this.increasePerLevel=increasePerLevel; }
	}

}
