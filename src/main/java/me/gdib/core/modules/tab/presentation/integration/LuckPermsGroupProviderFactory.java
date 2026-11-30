package me.gdib.core.modules.tab.presentation.integration;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;

import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;

public final class LuckPermsGroupProviderFactory {

    private LuckPermsGroupProviderFactory() {
    }

    public static TabGroupMembershipProvider create() {

        LuckPerms luckPerms = LuckPermsProvider.get();

        return new LuckPermsGroupProvider(luckPerms);
    }
}
