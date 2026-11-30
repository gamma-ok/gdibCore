package me.gdib.core.modules.tab.presentation.integration;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import org.bukkit.entity.Player;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.query.QueryOptions;

import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;

public final class LuckPermsGroupProvider
        implements TabGroupMembershipProvider {

    private final LuckPerms luckPerms;

    public LuckPermsGroupProvider(LuckPerms luckPerms) {

        this.luckPerms = Objects.requireNonNull(
                luckPerms,
                "LuckPerms cannot be null"
        );
    }

    @Override
    public Set<String> getGroups(Player player) {

        Objects.requireNonNull(
                player,
                "Player cannot be null"
        );

        User user = luckPerms.getUserManager()
                .getUser(player.getUniqueId());

        if (user == null) {
            return Collections.emptySet();
        }

        QueryOptions queryOptions =
                luckPerms.getContextManager().getQueryOptions(player);

        Set<String> groups = new LinkedHashSet<>();

        for (Group group : user.getInheritedGroups(queryOptions)) {
            groups.add(group.getName());
        }

        return Collections.unmodifiableSet(groups);
    }
}
