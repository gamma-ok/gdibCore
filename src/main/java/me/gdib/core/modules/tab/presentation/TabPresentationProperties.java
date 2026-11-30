package me.gdib.core.modules.tab.presentation;

import java.util.Objects;

public final class TabPresentationProperties {

	private final String tabPrefix;
	private final String tabSuffix;
	private final String customTabName;
	private final String tagPrefix;
	private final String tagSuffix;

	public TabPresentationProperties(String tabPrefix, String tabSuffix, String customTabName, String tagPrefix,
			String tagSuffix) {
		this.tabPrefix = tabPrefix;
		this.tabSuffix = tabSuffix;
		this.customTabName = customTabName;
		this.tagPrefix = tagPrefix;
		this.tagSuffix = tagSuffix;
	}

	public static TabPresentationProperties empty() {
		return new TabPresentationProperties(null, null, null, null, null);
	}

	/**
	 * Combines these properties with another set. Non-null values from the override
	 * take precedence.
	 */
	public TabPresentationProperties merge(TabPresentationProperties override) {
		Objects.requireNonNull(override, "Override cannot be null");

		return new TabPresentationProperties(override.tabPrefix != null ? override.tabPrefix : tabPrefix,

				override.tabSuffix != null ? override.tabSuffix : tabSuffix,

				override.customTabName != null ? override.customTabName : customTabName,

				override.tagPrefix != null ? override.tagPrefix : tagPrefix,

				override.tagSuffix != null ? override.tagSuffix : tagSuffix);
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
