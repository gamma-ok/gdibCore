package me.gdib.core.modules.tab.presentation.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.tab.presentation.TabPresentationGroup;
import me.gdib.core.modules.tab.presentation.TabPresentationProperties;

public final class TabGroupsConfig {

	private static final String FILE_NAME = "modules/tab/groups.yml";
	private static final String DEFAULT_GROUP = "_DEFAULT_";

	private final ConfigManager configManager;

	private FileConfiguration configuration;

	private Map<String, TabPresentationGroup> groups;
	private List<TabPresentationGroup> orderedGroups;

	private Map<String, Map<String, TabPresentationProperties>> worldOverrides;

	public TabGroupsConfig(ModuleContext context) {
		Objects.requireNonNull(context, "Module context cannot be null");

		this.configManager = context.getService(ConfigManager.class);

		load();
	}

	public void load() {
		configuration = configManager.loadConfig(FILE_NAME);
		loadGroups();
		loadWorldOverrides();
	}

	public void reload() {
		configManager.reloadConfig(FILE_NAME);
		configuration = configManager.getConfig(FILE_NAME);

		loadGroups();
		loadWorldOverrides();
	}

	private void loadGroups() {
		Map<String, TabPresentationGroup> loadedGroups = new LinkedHashMap<>();
		List<TabPresentationGroup> loadedOrder = new ArrayList<>();

		for (String groupName : configuration.getKeys(false)) {

			// "per-world" is a reserved configuration section.
			if ("per-world".equalsIgnoreCase(groupName)) {
				continue;
			}

			String normalizedName = normalizeName(groupName);

			if (loadedGroups.containsKey(normalizedName)) {
				throw new IllegalStateException("Duplicate presentation group: " + groupName);
			}

			ConfigurationSection groupSection = configuration.getConfigurationSection(groupName);

			if (groupSection == null) {
				throw new IllegalStateException("Invalid presentation group configuration: " + groupName);
			}

			TabPresentationProperties properties = readProperties(groupSection);

			TabPresentationGroup group = new TabPresentationGroup(groupName, properties, Collections.emptyMap());

			loadedGroups.put(normalizedName, group);
			loadedOrder.add(group);
		}

		if (!loadedGroups.containsKey(normalizeName(DEFAULT_GROUP))) {
			throw new IllegalStateException("The " + DEFAULT_GROUP + " presentation group is required.");
		}

		groups = Collections.unmodifiableMap(loadedGroups);
		orderedGroups = Collections.unmodifiableList(loadedOrder);
	}

	private void loadWorldOverrides() {

		Map<String, Map<String, TabPresentationProperties>> loaded = new LinkedHashMap<>();

		ConfigurationSection worlds = configuration.getConfigurationSection("per-world");

		if (worlds != null) {

			for (String worldName : worlds.getKeys(false)) {

				ConfigurationSection worldSection = worlds.getConfigurationSection(worldName);

				if (worldSection == null) {
					throw new IllegalStateException("Invalid world configuration: " + worldName);
				}

				Map<String, TabPresentationProperties> worldGroups = new LinkedHashMap<>();

				for (String groupName : worldSection.getKeys(false)) {

					String normalizedGroup = normalizeName(groupName);

					if (!groups.containsKey(normalizedGroup)) {
						throw new IllegalStateException(
								"Unknown presentation group '" + groupName + "' in world '" + worldName + "'.");
					}

					ConfigurationSection groupSection = worldSection.getConfigurationSection(groupName);

					if (groupSection == null) {
						throw new IllegalStateException(
								"Invalid group override '" + groupName + "' in world '" + worldName + "'.");
					}

					worldGroups.put(normalizedGroup, readProperties(groupSection));
				}

				loaded.put(normalizeName(worldName), Collections.unmodifiableMap(worldGroups));
			}
		}

		worldOverrides = Collections.unmodifiableMap(loaded);
	}

	private TabPresentationProperties readProperties(ConfigurationSection section) {

		return new TabPresentationProperties(section.getString("tabprefix"), section.getString("tabsuffix"),
				section.getString("customtabname"), section.getString("tagprefix"), section.getString("tagsuffix"));
	}

	private String normalizeName(String name) {
		return name.toLowerCase(Locale.ROOT);
	}

	public TabPresentationGroup getGroup(String name) {

		if (name == null) {
			return null;
		}

		return groups.get(normalizeName(name));
	}

	public TabPresentationGroup getDefaultGroup() {
		return getGroup(DEFAULT_GROUP);
	}

	public TabPresentationProperties getWorldDefaultProperties(String worldName) {

		if (worldName == null) {
			return null;
		}

		Map<String, TabPresentationProperties> overrides = worldOverrides.get(normalizeName(worldName));

		return overrides == null ? null : overrides.get(normalizeName(DEFAULT_GROUP));
	}

	public TabPresentationProperties getWorldGroupProperties(String worldName, String groupName) {

		if (worldName == null || groupName == null) {
			return null;
		}

		Map<String, TabPresentationProperties> overrides = worldOverrides.get(normalizeName(worldName));

		return overrides == null ? null : overrides.get(normalizeName(groupName));
	}

	public List<TabPresentationGroup> getOrderedGroups() {
		return orderedGroups;
	}

	public List<TabPresentationGroup> getGroups() {
		return orderedGroups;
	}

	public boolean hasGroup(String name) {
		return getGroup(name) != null;
	}

	public int getGroupCount() {
		return groups.size();
	}

	public FileConfiguration getConfiguration() {
		return configuration;
	}

	public void unload() {

		if (configManager.isLoaded(FILE_NAME)) {
			configManager.unloadConfig(FILE_NAME);
		}

		configuration = null;
		groups = Collections.emptyMap();
		orderedGroups = Collections.emptyList();
		worldOverrides = Collections.emptyMap();
	}
}
