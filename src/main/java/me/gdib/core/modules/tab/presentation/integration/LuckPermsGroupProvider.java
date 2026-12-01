package me.gdib.core.modules.tab.presentation.integration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.bukkit.entity.Player;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.query.QueryOptions;

import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;

public final class LuckPermsGroupProvider implements TabGroupMembershipProvider {

	private final LuckPerms luckPerms;

	public LuckPermsGroupProvider(LuckPerms luckPerms) {

		this.luckPerms = Objects.requireNonNull(luckPerms, "LuckPerms cannot be null");
	}

	@Override
	public Map<String, Integer> getGroupsWithWeights(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		User user = luckPerms.getUserManager().getUser(player.getUniqueId());

		if (user == null) {
			return Collections.emptyMap();
		}

		QueryOptions queryOptions = luckPerms.getContextManager().getQueryOptions(player);

		Map<String, Integer> groups = new LinkedHashMap<>();

		for (Group group : user.getInheritedGroups(queryOptions)) {

			int weight = group.getWeight().orElse(0);

			groups.put(group.getName(), weight);
		}

		return Collections.unmodifiableMap(groups);
	}
}
