package me.gdib.core.modules.tab.group.model;

import java.util.Objects;

public final class TabFormattedGroup {

    private final String groupName;
    private final String tabPrefix;
    private final String tabSuffix;
    private final String customTabName;
    private final String tagPrefix;
    private final String tagSuffix;

    public TabFormattedGroup(
            String groupName,
            String tabPrefix,
            String tabSuffix,
            String customTabName,
            String tagPrefix,
            String tagSuffix
    ) {
        this.groupName = Objects.requireNonNull(groupName);

        this.tabPrefix = Objects.requireNonNull(tabPrefix);
        this.tabSuffix = Objects.requireNonNull(tabSuffix);
        this.customTabName = Objects.requireNonNull(customTabName);
        this.tagPrefix = Objects.requireNonNull(tagPrefix);
        this.tagSuffix = Objects.requireNonNull(tagSuffix);
    }

    public String getGroupName() {
        return groupName;
    }

    public String getTabPrefix() {
        return tabPrefix;
    }

    public String getTabSuffix() {
        return tabSuffix;
    }

    public String getCustomTabName() {
        return customTabName;
    }

    public String getTagPrefix() {
        return tagPrefix;
    }

    public String getTagSuffix() {
        return tagSuffix;
    }

    public String getTabDisplayName(String playerName) {
        return tabPrefix + customTabName + tabSuffix;
    }

    public String getTagDisplayName(String playerName) {
        return tagPrefix + playerName + tagSuffix;
    }
}
