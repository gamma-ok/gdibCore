package me.gdib.core.modules.tab.presentation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class TabPresentationGroup {

	private final String name;
	private final TabPresentationProperties properties;

	private final Map<String, TabPresentationProperties> worldOverrides;

	public TabPresentationGroup(String name, TabPresentationProperties properties,
			Map<String, TabPresentationProperties> worldOverrides) {
		this.name = Objects.requireNonNull(name, "Group name cannot be null");

		this.properties = Objects.requireNonNull(properties, "Properties cannot be null");

		Objects.requireNonNull(worldOverrides, "World overrides cannot be null");

		Map<String, TabPresentationProperties> normalized = new LinkedHashMap<>();

		worldOverrides.forEach((world, override) -> {
			Objects.requireNonNull(world, "World name cannot be null");
			Objects.requireNonNull(override, "World properties cannot be null");

			normalized.put(world.toLowerCase(Locale.ROOT), override);
		});

		this.worldOverrides = Collections.unmodifiableMap(normalized);
	}

	public String getName() {
		return name;
	}

	public TabPresentationProperties getProperties() {
		return properties;
	}

	public TabPresentationProperties getWorldOverride(String worldName) {
		if (worldName == null) {
			return null;
		}

		return worldOverrides.get(worldName.toLowerCase(Locale.ROOT));
	}

	public Map<String, TabPresentationProperties> getWorldOverrides() {
		return worldOverrides;
	}

	public TabPresentationProperties getPropertiesForWorld(String worldName) {
		TabPresentationProperties override = getWorldOverride(worldName);

		return override == null ? properties : properties.merge(override);
	}
}
