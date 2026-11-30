package me.gdib.core.modules.tab.presentation;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import me.gdib.core.modules.tab.presentation.config.TabGroupsConfig;

public final class TabPresentationGroupAssignmentManager {

    private final TabGroupsConfig groupsConfig;

    private final Map<UUID, String> assignments;

    public TabPresentationGroupAssignmentManager(
            TabGroupsConfig groupsConfig
    ) {
        this.groupsConfig = Objects.requireNonNull(
                groupsConfig,
                "Groups config cannot be null"
        );

        this.assignments = new HashMap<>();
    }

    public void assign(UUID playerId, String groupName) {

        Objects.requireNonNull(
                playerId,
                "Player UUID cannot be null"
        );

        Objects.requireNonNull(
                groupName,
                "Group name cannot be null"
        );

        if (!groupsConfig.hasGroup(groupName)) {
            throw new IllegalArgumentException(
                    "Unknown presentation group: " + groupName
            );
        }

        assignments.put(
                playerId,
                groupsConfig.getGroup(groupName).getName()
        );
    }

    public void unassign(UUID playerId) {

        Objects.requireNonNull(
                playerId,
                "Player UUID cannot be null"
        );

        assignments.remove(playerId);
    }

    public String getAssignedGroup(UUID playerId) {

        return assignments.get(playerId);
    }

    public boolean hasAssignment(UUID playerId) {

        return assignments.containsKey(playerId);
    }

    public Map<UUID, String> getAssignments() {

        return Collections.unmodifiableMap(
                new HashMap<>(assignments)
        );
    }

    public int getAssignmentCount() {

        return assignments.size();
    }

    public void clear() {

        assignments.clear();
    }
}
