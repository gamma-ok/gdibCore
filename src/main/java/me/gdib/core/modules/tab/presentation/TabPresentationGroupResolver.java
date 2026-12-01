package me.gdib.core.modules.tab.presentation;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.presentation.config.TabGroupsConfig;

public final class TabPresentationGroupResolver {

	private static final String DEFAULT_GROUP = "_DEFAULT_";

	private final TabGroupsConfig groupsConfig;

	private final TabPresentationGroupAssignmentManager assignmentManager;

	private final TabGroupMembershipProvider membershipProvider;

	public TabPresentationGroupResolver(TabGroupsConfig groupsConfig,
			TabPresentationGroupAssignmentManager assignmentManager, TabGroupMembershipProvider membershipProvider) {

		this.groupsConfig = Objects.requireNonNull(groupsConfig, "Groups config cannot be null");

		this.assignmentManager = Objects.requireNonNull(assignmentManager, "Assignment manager cannot be null");

		this.membershipProvider = membershipProvider;
	}

	/**
	 * Resolves the effective presentation group.
	 *
	 * Priority: 1. Manual assignment. 2. Highest LuckPerms group weight. 3.
	 * _DEFAULT_ fallback.
	 */
	public TabPresentationGroup resolve(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		// 1. Manual assignment has priority.
		UUID playerId = player.getUniqueId();

		String assignedGroup = assignmentManager.getAssignedGroup(playerId);

		if (assignedGroup != null) {

			TabPresentationGroup group = groupsConfig.getGroup(assignedGroup);

			if (group != null && !isDefaultGroup(group.getName())) {
				return group;
			}
		}

		// 2. Resolve the highest-weight LuckPerms group.
		if (membershipProvider != null) {

			Map<String, Integer> playerGroups = membershipProvider.getGroupsWithWeights(player);

			if (playerGroups != null && !playerGroups.isEmpty()) {

				TabPresentationGroup selectedGroup = null;

				int highestWeight = Integer.MIN_VALUE;

				for (Map.Entry<String, Integer> entry : playerGroups.entrySet()) {

					String groupName = entry.getKey();

					if (groupName == null) {
						continue;
					}

					TabPresentationGroup group = groupsConfig.getGroup(groupName);

					if (group == null || isDefaultGroup(group.getName())) {
						continue;
					}

					int weight = entry.getValue() != null ? entry.getValue() : 0;

					if (selectedGroup == null || weight > highestWeight || (weight == highestWeight
							&& compareGroupNames(group.getName(), selectedGroup.getName()) < 0)) {

						selectedGroup = group;
						highestWeight = weight;
					}
				}

				if (selectedGroup != null) {
					return selectedGroup;
				}
			}
		}

		// 3. Fallback.
		return groupsConfig.getDefaultGroup();
	}

	/**
	 * Resolves global and per-world properties.
	 *
	 * Inheritance: global _DEFAULT_ -> global player group -> per-world _DEFAULT_
	 * -> per-world player group
	 */
	public TabPresentationProperties resolveProperties(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		TabPresentationGroup defaultGroup = groupsConfig.getDefaultGroup();

		TabPresentationGroup selectedGroup = resolve(player);

		if (defaultGroup == null || selectedGroup == null) {
			return TabPresentationProperties.empty();
		}

		String worldName = player.getWorld().getName();

		TabPresentationProperties properties = defaultGroup.getProperties();

		// Global properties of the selected group.
		if (!isDefaultGroup(selectedGroup.getName())) {
			properties = properties.merge(selectedGroup.getProperties());
		}

		// World-specific default properties.
		TabPresentationProperties worldDefault = groupsConfig.getWorldDefaultProperties(worldName);

		if (worldDefault != null) {
			properties = properties.merge(worldDefault);
		}

		// World-specific properties of the selected group.
		if (!isDefaultGroup(selectedGroup.getName())) {

			TabPresentationProperties worldGroup = groupsConfig.getWorldGroupProperties(worldName,
					selectedGroup.getName());

			if (worldGroup != null) {
				properties = properties.merge(worldGroup);
			}
		}

		return properties;
	}

	private boolean isDefaultGroup(String groupName) {

		return DEFAULT_GROUP.equalsIgnoreCase(groupName);
	}

	private int compareGroupNames(String first, String second) {

		return first.toLowerCase(Locale.ROOT).compareTo(second.toLowerCase(Locale.ROOT));
	}

	/**
	 * Returns the highest LuckPerms weight inherited by the player.
	 *
	 * This value is independent of manual presentation assignments.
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
}
