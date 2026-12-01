package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import net.minecraft.server.v1_8_R3.PacketPlayOutScoreboardTeam;

public final class V1_8_R3TabPresentationTeamManager {

	/*
	 * Viewer UUID -> Target player UUID -> Team state
	 */
	private final Map<UUID, Map<UUID, TeamState>> registeredTeams = new LinkedHashMap<>();

	private final V1_8_R3TabTeamPacketFactory packetFactory;

	private final V1_8_R3PacketSender packetSender;

	public V1_8_R3TabPresentationTeamManager(V1_8_R3TabTeamPacketFactory packetFactory,
			V1_8_R3PacketSender packetSender) {
		this.packetFactory = Objects.requireNonNull(packetFactory, "TeamPacketFactory cannot be null");

		this.packetSender = Objects.requireNonNull(packetSender, "PacketSender cannot be null");
	}

	// =====================================================
	// REGISTRATION
	// =====================================================

	/**
	 * Creates a presentation team for a target player.
	 *
	 * If the team already exists: - Recreates it when the profile name changes. -
	 * Recreates it when the LuckPerms weight changes. - Updates its properties when
	 * only prefix or suffix changes.
	 */
	public void register(Player viewer, UUID targetPlayerId, int luckPermsWeight, String profileName, String prefix,
			String suffix) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		Objects.requireNonNull(targetPlayerId, "Target player UUID cannot be null");

		if (!viewer.isOnline()) {
			return;
		}

		validateProfileName(profileName);
		validateTeamProperties(prefix, suffix);

		UUID viewerId = viewer.getUniqueId();

		Map<UUID, TeamState> viewerTeams = registeredTeams.computeIfAbsent(viewerId, key -> new LinkedHashMap<>());

		TeamState current = viewerTeams.get(targetPlayerId);

		// Existing team.
		if (current != null) {

			boolean identityChanged = !current.profileName.equals(profileName)
					|| current.luckPermsWeight != luckPermsWeight;

			if (identityChanged) {

				// Remove the old team using its original weight.
				unregister(viewer, targetPlayerId);

				// Register a new team with the updated weight.
				register(viewer, targetPlayerId, luckPermsWeight, profileName, prefix, suffix);

				return;
			}

			updateProperties(viewer, targetPlayerId, prefix, suffix);

			return;
		}

		PacketPlayOutScoreboardTeam packet = packetFactory.createPresentationTeamPacket(targetPlayerId, luckPermsWeight,
				profileName, prefix, suffix);

		packetSender.send(viewer, packet);

		viewerTeams.put(targetPlayerId, new TeamState(profileName, luckPermsWeight, prefix, suffix));
	}

	// =====================================================
	// PROPERTY UPDATES
	// =====================================================

	/**
	 * Updates the prefix and suffix of an existing team.
	 *
	 * Does nothing when the properties have not changed.
	 */
	public void updateProperties(Player viewer, UUID targetPlayerId, String prefix, String suffix) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		Objects.requireNonNull(targetPlayerId, "Target player UUID cannot be null");

		validateTeamProperties(prefix, suffix);

		if (!viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		Map<UUID, TeamState> viewerTeams = registeredTeams.get(viewerId);

		if (viewerTeams == null) {
			throw new IllegalStateException("No presentation teams are registered for this viewer.");
		}

		TeamState current = viewerTeams.get(targetPlayerId);

		if (current == null) {
			throw new IllegalStateException("No presentation team is registered for this player.");
		}

		if (current.prefix.equals(prefix) && current.suffix.equals(suffix)) {
			return;
		}

		PacketPlayOutScoreboardTeam packet = packetFactory.createUpdatePresentationTeamPacket(targetPlayerId,
				current.luckPermsWeight, prefix, suffix);

		packetSender.send(viewer, packet);

		current.prefix = prefix;
		current.suffix = suffix;
	}

	// =====================================================
	// UNREGISTRATION
	// =====================================================

	/**
	 * Removes a target player's presentation team.
	 */
	public void unregister(Player viewer, UUID targetPlayerId) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		Objects.requireNonNull(targetPlayerId, "Target player UUID cannot be null");

		UUID viewerId = viewer.getUniqueId();

		Map<UUID, TeamState> viewerTeams = registeredTeams.get(viewerId);

		if (viewerTeams == null) {
			return;
		}

		TeamState current = viewerTeams.get(targetPlayerId);

		if (current == null) {
			return;
		}

		if (viewer.isOnline()) {
			packetSender.send(viewer,
					packetFactory.createRemovePresentationTeamPacket(targetPlayerId, current.luckPermsWeight));
		}

		viewerTeams.remove(targetPlayerId);

		if (viewerTeams.isEmpty()) {
			registeredTeams.remove(viewerId);
		}
	}

	// =====================================================
	// CLEANUP
	// =====================================================

	/**
	 * Removes all presentation teams belonging to a viewer.
	 */
	public void clear(Player viewer) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		clear(viewer.getUniqueId(), viewer);
	}

	/**
	 * Removes all presentation teams for a viewer UUID.
	 */
	public void clear(UUID viewerId, Player viewer) {
		ensureMainThread();

		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		if (!viewerId.equals(viewer.getUniqueId())) {
			throw new IllegalArgumentException("Viewer UUID does not match the player.");
		}

		Map<UUID, TeamState> viewerTeams = registeredTeams.remove(viewerId);

		if (viewerTeams == null || !viewer.isOnline()) {
			return;
		}

		for (Map.Entry<UUID, TeamState> entry : viewerTeams.entrySet()) {

			UUID targetPlayerId = entry.getKey();

			TeamState state = entry.getValue();

			packetSender.send(viewer,
					packetFactory.createRemovePresentationTeamPacket(targetPlayerId, state.luckPermsWeight));
		}
	}

	/**
	 * Forgets team state after the viewer disconnects.
	 */
	public void forget(UUID viewerId) {
		ensureMainThread();

		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		registeredTeams.remove(viewerId);
	}

	// =====================================================
	// STATE QUERIES
	// =====================================================

	public boolean isRegistered(UUID viewerId, UUID targetPlayerId) {
		ensureMainThread();

		validateUUIDs(viewerId, targetPlayerId);

		Map<UUID, TeamState> viewerTeams = registeredTeams.get(viewerId);

		return viewerTeams != null && viewerTeams.containsKey(targetPlayerId);
	}

	public String getProfileName(UUID viewerId, UUID targetPlayerId) {
		ensureMainThread();

		validateUUIDs(viewerId, targetPlayerId);

		TeamState state = getTeamState(viewerId, targetPlayerId);

		return state == null ? null : state.profileName;
	}

	public String getPrefix(UUID viewerId, UUID targetPlayerId) {
		ensureMainThread();

		validateUUIDs(viewerId, targetPlayerId);

		TeamState state = getTeamState(viewerId, targetPlayerId);

		return state == null ? null : state.prefix;
	}

	public String getSuffix(UUID viewerId, UUID targetPlayerId) {
		ensureMainThread();

		validateUUIDs(viewerId, targetPlayerId);

		TeamState state = getTeamState(viewerId, targetPlayerId);

		return state == null ? null : state.suffix;
	}

	/**
	 * Returns the LuckPerms weight stored for a target player.
	 */
	public Integer getLuckPermsWeight(UUID viewerId, UUID targetPlayerId) {
		ensureMainThread();

		validateUUIDs(viewerId, targetPlayerId);

		TeamState state = getTeamState(viewerId, targetPlayerId);

		return state == null ? null : state.luckPermsWeight;
	}

	/**
	 * Returns a snapshot of registered target players.
	 */
	public Map<UUID, String> getRegisteredTeams(UUID viewerId) {
		ensureMainThread();

		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		Map<UUID, TeamState> viewerTeams = registeredTeams.get(viewerId);

		if (viewerTeams == null) {
			return Collections.emptyMap();
		}

		Map<UUID, String> result = new LinkedHashMap<>();

		viewerTeams.forEach((targetId, state) -> result.put(targetId, state.profileName));

		return Collections.unmodifiableMap(result);
	}

	public int getTeamCount(UUID viewerId) {
		ensureMainThread();

		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		Map<UUID, TeamState> viewerTeams = registeredTeams.get(viewerId);

		return viewerTeams == null ? 0 : viewerTeams.size();
	}

	// =====================================================
	// INTERNAL METHODS
	// =====================================================

	private TeamState getTeamState(UUID viewerId, UUID targetPlayerId) {
		Map<UUID, TeamState> viewerTeams = registeredTeams.get(viewerId);

		return viewerTeams == null ? null : viewerTeams.get(targetPlayerId);
	}

	private void validateUUIDs(UUID viewerId, UUID targetPlayerId) {
		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		Objects.requireNonNull(targetPlayerId, "Target player UUID cannot be null");
	}

	private void validateProfileName(String profileName) {
		Objects.requireNonNull(profileName, "Profile name cannot be null");

		if (profileName.isBlank() || profileName.length() > 16) {
			throw new IllegalArgumentException("Profile name must contain between 1 and 16 characters.");
		}
	}

	private void validateTeamProperties(String prefix, String suffix) {
		Objects.requireNonNull(prefix, "Prefix cannot be null");

		Objects.requireNonNull(suffix, "Suffix cannot be null");

		if (prefix.length() > 16) {
			throw new IllegalArgumentException("Team prefix cannot exceed 16 characters.");
		}

		if (suffix.length() > 16) {
			throw new IllegalArgumentException("Team suffix cannot exceed 16 characters.");
		}
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("Presentation team management must run " + "on the main server thread.");
		}
	}

	// =====================================================
	// TEAM STATE
	// =====================================================

	private static final class TeamState {

		private final String profileName;

		private final int luckPermsWeight;

		private String prefix;

		private String suffix;

		private TeamState(String profileName, int luckPermsWeight, String prefix, String suffix) {
			this.profileName = profileName;
			this.luckPermsWeight = luckPermsWeight;
			this.prefix = prefix;
			this.suffix = suffix;
		}
	}
}
