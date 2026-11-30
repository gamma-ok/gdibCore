package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationProperties;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPresentationTeamSynchronizer implements TabPresentationSynchronizer {

	private final V1_8_R3TabPresentationTeamManager teamManager;
	private final TabPresentationGroupResolver groupResolver;
	private final TabPlaceholderService placeholderService;

	private final Set<String> warnedInvalidProperties = new HashSet<>();

	public V1_8_R3TabPresentationTeamSynchronizer(V1_8_R3TabPresentationTeamManager teamManager,
			TabPresentationGroupResolver groupResolver, TabPlaceholderService placeholderService) {
		this.teamManager = Objects.requireNonNull(teamManager, "PresentationTeamManager cannot be null");
		this.groupResolver = Objects.requireNonNull(groupResolver, "GroupResolver cannot be null");
		this.placeholderService = Objects.requireNonNull(placeholderService, "PlaceholderService cannot be null");
	}

	/**
	 * Synchronizes presentation teams for every online viewer.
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

			// 5. Resolve internal and PlaceholderAPI placeholders.
			prefix = placeholderService.parse(target, prefix);
			suffix = placeholderService.parse(target, suffix);

			// 6. Validate the Minecraft 1.8 team property limit.
			prefix = validateProperty(target, "prefix", prefix);
			suffix = validateProperty(target, "suffix", suffix);

			teamManager.register(viewer, target.getUniqueId(), target.getName(), prefix, suffix);
		}
	}

	/**
	 * Validates a team property against the 16-character limit. Invalid values are
	 * replaced with an empty string, never truncated.
	 */
	private String validateProperty(Player target, String property, String value) {
		String warningKey = target.getUniqueId() + ":" + property;

		if (value.length() <= 16) {
			warnedInvalidProperties.remove(warningKey);
			return value;
		}

		if (warnedInvalidProperties.add(warningKey)) {
			Bukkit.getLogger()
					.warning("[gdibCore] TAB: The " + property + " for player " + target.getName()
							+ " exceeds the Minecraft 1.8 limit of 16 characters. "
							+ "The property will be displayed empty. " + "Current length: " + value.length());
		}

		return "";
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

	private String normalize(String value) {
		return value == null ? "" : value;
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("Presentation synchronization must run " + "on the main server thread.");
		}
	}
}
