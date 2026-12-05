package me.gdib.core.modules.tab.layout;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;
import me.gdib.core.modules.tab.layout.model.TabPlayerGroupAssignment;
import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;

public final class TabPlayerGroupResolver {

	private final TabLayoutManager layoutManager;
	private final TabPlayerGroupAssignmentManager assignmentManager;
	private final TabGroupMembershipProvider membershipProvider;

	public TabPlayerGroupResolver(TabLayoutManager layoutManager, TabPlayerGroupAssignmentManager assignmentManager,
			TabGroupMembershipProvider membershipProvider) {
		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.assignmentManager = Objects.requireNonNull(assignmentManager,
				"TabPlayerGroupAssignmentManager cannot be null");

		this.membershipProvider = membershipProvider;
	}

	/**
	 * Resolves the player section assigned to a player.
	 *
	 * Manual assignments have the highest priority. Otherwise, sections are
	 * evaluated in configuration order. Sections without permissions are used as
	 * fallbacks.
	 *
	 * @param player player whose section must be resolved
	 * @return resolved player section, or null if none matches
	 */
	public PlayerSection resolve(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		UUID playerId = player.getUniqueId();

		// 1. Manual section assignment has the highest priority.
		TabPlayerGroupAssignment manualAssignment = assignmentManager.getAssignment(playerId);

		if (manualAssignment != null) {

			PlayerSection assignedSection = layoutManager.getPlayerSection(manualAssignment.getGroupName());

			if (assignedSection != null) {
				return assignedSection;
			}
		}

		// 2. Resolve the first matching permission-based section.
		List<PlayerSection> sections = layoutManager.getPlayerSections();

		PlayerSection fallbackSection = null;

		for (PlayerSection section : sections) {

			// Sections without permissions apply to everyone else.
			if (!section.hasPermission()) {

				if (fallbackSection == null) {
					fallbackSection = section;
				}

				continue;
			}

			// The first matching permission-based section wins.
			if (player.hasPermission(section.getPermission())) {
				return section;
			}
		}

		// 3. Use the fallback section if no permission matched.
		return fallbackSection;
	}

	/**
	 * Returns the highest LuckPerms weight inherited by the player.
	 *
	 * This value is independent of the resolved player section and manual section
	 * assignments.
	 *
	 * @param player player whose LuckPerms weight must be obtained
	 * @return highest inherited weight, or 0 if unavailable
	 */
	public int getLuckPermsWeight(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		if (membershipProvider == null) {
			return 0;
		}

		Map<String, Integer> playerGroups = membershipProvider.getGroupsWithWeights(player);

		if (playerGroups == null || playerGroups.isEmpty()) {
			return 0;
		}

		int highestWeight = 0;

		for (Integer weight : playerGroups.values()) {

			if (weight != null && weight > highestWeight) {
				highestWeight = weight;
			}
		}

		return highestWeight;
	}

	/**
	 * Checks whether the player has a valid resolved section.
	 *
	 * @param player player to check
	 * @return true if a section was resolved
	 */
	public boolean hasResolvedGroup(Player player) {
		return resolve(player) != null;
	}
}
