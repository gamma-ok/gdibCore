package me.gdib.core.modules.tab.presentation;

import java.util.Objects;

public final class TabPresentationGroup {

	private final String name;
	private final TabPresentationProperties properties;

	public TabPresentationGroup(String name, TabPresentationProperties properties) {
		this.name = Objects.requireNonNull(name, "Group name cannot be null");
		this.properties = Objects.requireNonNull(properties, "Properties cannot be null");
	}

	public String getName() {
		return name;
	}

	public TabPresentationProperties getProperties() {
		return properties;
	}

}
