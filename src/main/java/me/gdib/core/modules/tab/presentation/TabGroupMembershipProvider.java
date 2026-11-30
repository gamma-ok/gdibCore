package me.gdib.core.modules.tab.presentation;

import java.util.Set;

import org.bukkit.entity.Player;

public interface TabGroupMembershipProvider {

    Set<String> getGroups(Player player);

}
