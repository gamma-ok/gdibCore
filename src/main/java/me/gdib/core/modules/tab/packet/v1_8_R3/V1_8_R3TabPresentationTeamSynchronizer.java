package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationProperties;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPresentationTeamSynchronizer implements TabPresentationSynchronizer {

	private final V1_8_R3TabPresentationTeamManager teamManager;

	private final TabPresentationGroupResolver groupResolver;

	public V1_8_R3TabPresentationTeamSynchronizer(V1_8_R3TabPresentationTeamManager teamManager,
			TabPresentationGroupResolver groupResolver) {
		this.teamManager = Objects.requireNonNull(teamManager, "PresentationTeamManager cannot be null");

		this.groupResolver = Objects.requireNonNull(groupResolver, "GroupResolver cannot be null");
	}

	/**
	 * Synchronizes presentation teams for every online viewer.
	 *
	 * Each viewer receives the presentation properties of every online target
	 * player.
	 */
	public void synchronize() {
		ensureMainThread();

		for (Player viewer : Bukkit.getOnlinePlayers()) {
			synchronize(viewer);
		}
	}

	/**
	 * Synchronizes presentation teams for one viewer.
	 */
	public void synchronize(Player viewer) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		if (!viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		Map<UUID, Player> desiredPlayers = new LinkedHashMap<>();

		// 1. Build the desired target player list.
		for (Player target : Bukkit.getOnlinePlayers()) {

			if (target == null || !target.isOnline()) {
				continue;
			}

			desiredPlayers.put(target.getUniqueId(), target);
		}

		// 2. Retrieve current registrations.
		Map<UUID, String> currentTeams = teamManager.getRegisteredTeams(viewerId);

		// 3. Remove teams belonging to offline players.
		for (UUID targetId : currentTeams.keySet()) {

			if (!desiredPlayers.containsKey(targetId)) {
				teamManager.unregister(viewer, targetId);
			}
		}

		// 4. Register or update all online players.
		for (Player target : desiredPlayers.values()) {

			TabPresentationProperties properties = groupResolver.resolveProperties(target);

			Objects.requireNonNull(properties, "GroupResolver cannot return null properties");

			String prefix = normalize(properties.getTagPrefix());
			String suffix = normalize(properties.getTagSuffix());

			teamManager.register(viewer, target.getUniqueId(), target.getName(), prefix, suffix);
		}
	}

	/**
	 * Removes all presentation teams belonging to a viewer.
	 */
	public void clear(Player viewer) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		teamManager.clear(viewer);
	}

	/**
	 * Forgets the state of a disconnected viewer.
	 */
	public void forget(UUID viewerId) {
		ensureMainThread();

		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		teamManager.forget(viewerId);
	}

	/**
	 * Converts null properties into empty strings.
	 */
	private String normalize(String value) {
		return value == null ? "" : value;
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("Presentation synchronization must run " + "on the main server thread.");
		}
	}
}
