package me.gdib.core.modules.tab.group.manager;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.group.model.TabGroup;

public final class TabGroupResolver {

    private final TabGroupManager groupManager;
    private final TabGroupAssignmentManager assignmentManager;

    public TabGroupResolver(
            TabGroupManager groupManager,
            TabGroupAssignmentManager assignmentManager
    ) {
        this.groupManager = Objects.requireNonNull(
                groupManager, "TabGroupManager cannot be null"
        );

        this.assignmentManager = Objects.requireNonNull(
                assignmentManager,
                "TabGroupAssignmentManager cannot be null"
        );
    }

    public TabGroup resolve(Player player) {
        Objects.requireNonNull(player, "Player cannot be null");

        // 1. Manual assignment has the highest priority.
        String assignedGroup =
                assignmentManager.getAssignedGroup(player);

        if (assignedGroup != null) {
            TabGroup group = groupManager.getGroup(assignedGroup);

            if (group != null) {
                return group;
            }

            // Remove invalid assignment if the group no longer exists.
            assignmentManager.remove(player);
        }

        // 2. Find the highest-priority group matching player permissions.
        Optional<TabGroup> matchingGroup = groupManager.getGroups()
                .values()
                .stream()
                .filter(group -> group.getPermission() != null)
                .filter(group -> !group.getPermission().isBlank())
                .filter(group -> player.hasPermission(group.getPermission()))
                .max(
                        Comparator.comparingInt(TabGroup::getPriority)
                                .thenComparing(
                                        TabGroup::getName,
                                        String.CASE_INSENSITIVE_ORDER
                                )
                );

        // 3. Return the matching group or the default group.
        return matchingGroup.orElseGet(groupManager::getDefaultGroup);
    }
}
