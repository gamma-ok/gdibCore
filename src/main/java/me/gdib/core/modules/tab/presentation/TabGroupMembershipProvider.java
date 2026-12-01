package me.gdib.core.modules.tab.presentation;

import java.util.Map;

import org.bukkit.entity.Player;

public interface TabGroupMembershipProvider {

	/**
	 * Returns the inherited groups and their LuckPerms weights.
	 *
	 * Group name -> Group weight.
	 */
	Map<String, Integer> getGroupsWithWeights(Player player);

}
