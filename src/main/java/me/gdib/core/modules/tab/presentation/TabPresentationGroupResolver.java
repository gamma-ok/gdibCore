package me.gdib.core.modules.tab.presentation;

import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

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
	 * Priority: 1. Manual assignment. 2. LuckPerms inherited groups in YAML order.
	 * 3. _DEFAULT_.
	 */
	public TabPresentationGroup resolve(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		// 1. Manual assignment.
		String assignedGroup = assignmentManager.getAssignedGroup(player.getUniqueId());

		if (assignedGroup != null) {

			TabPresentationGroup group = groupsConfig.getGroup(assignedGroup);

			if (group != null && !isDefaultGroup(group.getName())) {
				return group;
			}
		}

		// 2. Groups provided by LuckPerms.
		if (membershipProvider != null) {

			Set<String> playerGroups = membershipProvider.getGroups(player);

			if (playerGroups != null && !playerGroups.isEmpty()) {

				Set<String> normalizedGroups = new HashSet<>();

				for (String group : playerGroups) {

					if (group != null) {
						normalizedGroups.add(normalizeName(group));
					}
				}

				for (TabPresentationGroup group : groupsConfig.getOrderedGroups()) {

					if (isDefaultGroup(group.getName())) {
						continue;
					}

					if (normalizedGroups.contains(normalizeName(group.getName()))) {
						return group;
					}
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

	private String normalizeName(String name) {
		return name.toLowerCase(Locale.ROOT);
	}
}
