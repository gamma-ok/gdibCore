package me.gdib.core.modules.tab.presentation;

import java.util.Map;
import java.util.Objects;

import org.bukkit.entity.Player;

public interface TabGroupMembershipProvider {

	/**
	 * Returns the inherited groups and their LuckPerms weights.
	 *
	 * Group name -> Group weight.
	 */
	Map<String, Integer> getGroupsWithWeights(Player player);

	default int getHighestWeight(Player player) {
		Objects.requireNonNull(player, "Player cannot be null");
		Map<String, Integer> groups = getGroupsWithWeights(player);
		if (groups == null || groups.isEmpty()) {
			return 0;
		}
		int highestWeight = 0;
		for (Integer weight : groups.values()) {
			if (weight != null && weight > highestWeight) {
				highestWeight = weight;
			}
		}
		return highestWeight;
	}

}
