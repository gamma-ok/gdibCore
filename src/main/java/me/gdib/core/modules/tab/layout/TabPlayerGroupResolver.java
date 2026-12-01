package me.gdib.core.modules.tab.layout;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.model.TabLayoutGroup;
import me.gdib.core.modules.tab.layout.model.TabPlayerGroupAssignment;
import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;

public final class TabPlayerGroupResolver {

	private static final String DEFAULT_GROUP = "_DEFAULT_";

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
	 * Resolves the Layout section assigned to a player.
	 *
	 * Manual assignments have priority. Otherwise, section permissions and
	 * configured priorities are used.
	 */
	public TabLayoutGroup resolve(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		UUID playerId = player.getUniqueId();

		// 1. Manual group assignment has the highest priority.
		TabPlayerGroupAssignment manualAssignment = assignmentManager.getAssignment(playerId);

		if (manualAssignment != null) {

			TabLayoutGroup assignedGroup = layoutManager.getGroup(manualAssignment.getGroupName());

			if (assignedGroup != null) {
				return assignedGroup;
			}
		}

		// 2. Find the highest-priority matching Layout section.
		TabLayoutGroup selectedGroup = null;

		for (Map.Entry<String, TabLayoutGroup> entry : layoutManager.getGroups().entrySet()) {

			TabLayoutGroup group = entry.getValue();

			// The default group is only a fallback.
			if (group.getName().equalsIgnoreCase(DEFAULT_GROUP)) {
				continue;
			}

			String permission = group.getPermission();

			// Groups without a permission match every player.
			boolean matches = permission == null || permission.isBlank() || player.hasPermission(permission);

			if (!matches) {
				continue;
			}

			if (selectedGroup == null || group.getPriority() > selectedGroup.getPriority()
					|| (group.getPriority() == selectedGroup.getPriority()
							&& group.getName().compareToIgnoreCase(selectedGroup.getName()) < 0)) {

				selectedGroup = group;
			}
		}

		if (selectedGroup != null) {
			return selectedGroup;
		}

		// 3. Use the default group when no other section matches.
		return layoutManager.getGroup(DEFAULT_GROUP);
	}

	/**
	 * Returns the highest LuckPerms weight inherited by the player.
	 *
	 * This value is independent of the Layout section and manual presentation
	 * assignments.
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

	public boolean hasResolvedGroup(Player player) {
		return resolve(player) != null;
	}
}
