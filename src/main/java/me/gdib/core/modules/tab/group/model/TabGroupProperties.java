package me.gdib.core.modules.tab.group.model;

public final class TabGroupProperties {

    private final String tabPrefix;
    private final String tabSuffix;
    private final String customTabName;
    private final String tagPrefix;
    private final String tagSuffix;

    public TabGroupProperties(
            String tabPrefix,
            String tabSuffix,
            String customTabName,
            String tagPrefix,
            String tagSuffix
    ) {
        this.tabPrefix = tabPrefix;
        this.tabSuffix = tabSuffix;
        this.customTabName = customTabName;
        this.tagPrefix = tagPrefix;
        this.tagSuffix = tagSuffix;
    }

    public TabGroupProperties merge(TabGroupProperties overrides) {
        if (overrides == null) {
            return this;
        }

        return new TabGroupProperties(
                valueOrDefault(overrides.tabPrefix, tabPrefix),
                valueOrDefault(overrides.tabSuffix, tabSuffix),
                valueOrDefault(overrides.customTabName, customTabName),
                valueOrDefault(overrides.tagPrefix, tagPrefix),
                valueOrDefault(overrides.tagSuffix, tagSuffix)
        );
    }

    private String valueOrDefault(String value, String fallback) {
        return value != null ? value : fallback;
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
}
