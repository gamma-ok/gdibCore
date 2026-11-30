package me.gdib.core.modules.tab.group.manager;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Player;

public final class TabGroupAssignmentManager {

    private final TabGroupManager groupManager;
    private final Map<UUID, String> assignments = new ConcurrentHashMap<>();

    public TabGroupAssignmentManager(TabGroupManager groupManager) {
        this.groupManager = groupManager;
    }

    public boolean assign(Player player, String groupName) {
        if (player == null || groupName == null) {
            return false;
        }

        if (!groupManager.exists(groupName)) {
            return false;
        }

        assignments.put(player.getUniqueId(), groupName);
        return true;
    }

    public boolean assign(UUID playerId, String groupName) {
        if (playerId == null || groupName == null) {
            return false;
        }

        if (!groupManager.exists(groupName)) {
            return false;
        }

        assignments.put(playerId, groupName);
        return true;
    }

    public boolean remove(Player player) {
        return player != null
                && assignments.remove(player.getUniqueId()) != null;
    }

    public boolean remove(UUID playerId) {
        return playerId != null
                && assignments.remove(playerId) != null;
    }

    public String getAssignedGroup(Player player) {
        if (player == null) {
            return null;
        }

        return assignments.get(player.getUniqueId());
    }

    public String getAssignedGroup(UUID playerId) {
        return playerId == null ? null : assignments.get(playerId);
    }

    public boolean hasAssignment(Player player) {
        return player != null
                && assignments.containsKey(player.getUniqueId());
    }

    public void clear() {
        assignments.clear();
    }

    public int getAssignmentCount() {
        return assignments.size();
    }
}
