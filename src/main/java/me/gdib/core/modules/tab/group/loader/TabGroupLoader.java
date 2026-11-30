package me.gdib.core.modules.tab.group.loader;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.modules.tab.group.config.TabGroupConfig;
import me.gdib.core.modules.tab.group.model.TabGroup;
import me.gdib.core.modules.tab.group.model.TabGroupProperties;

public final class TabGroupLoader {

    private static final String DEFAULT_GROUP = "_DEFAULT_";
    private static final String WORLD_SECTION = "per-world";

    private final TabGroupConfig groupConfig;

    public TabGroupLoader(TabGroupConfig groupConfig) {
        this.groupConfig = Objects.requireNonNull(
                groupConfig,
                "TabGroupConfig cannot be null"
        );
    }

    public Map<String, TabGroup> load() {

        FileConfiguration configuration =
                groupConfig.getConfiguration();

        ConfigurationSection defaultSection =
                configuration.getConfigurationSection(DEFAULT_GROUP);

        if (defaultSection == null) {
            throw new IllegalArgumentException(
                    "groups.yml must contain the _DEFAULT_ group."
            );
        }

        TabGroupProperties defaultProperties =
                readProperties(defaultSection);

        Map<String, WorldOverrides> worldOverrides =
                loadWorldOverrides(configuration);

        Map<String, TabGroup> loadedGroups =
                new LinkedHashMap<>();

        // Register the default group.
        loadedGroups.put(
                normalize(DEFAULT_GROUP),
                new TabGroup(
                        DEFAULT_GROUP,
                        null,
                        Integer.MIN_VALUE,
                        defaultProperties,
                        buildWorldOverrides(
                                DEFAULT_GROUP,
                                worldOverrides
                        )
                )
        );

        // Register the remaining groups.
        for (String groupName : configuration.getKeys(false)) {

            if (groupName.equalsIgnoreCase(DEFAULT_GROUP)
                    || groupName.equalsIgnoreCase(WORLD_SECTION)) {
                continue;
            }

            ConfigurationSection section =
                    configuration.getConfigurationSection(groupName);

            if (section == null) {
                continue;
            }

            TabGroupProperties properties =
                    defaultProperties.merge(readProperties(section));

            String permission = section.getString("permission");

            int priority = section.getInt("priority", 0);

            loadedGroups.put(
                    normalize(groupName),
                    new TabGroup(
                            groupName,
                            permission,
                            priority,
                            properties,
                            buildWorldOverrides(
                                    groupName,
                                    worldOverrides
                            )
                    )
            );
        }

        return Collections.unmodifiableMap(loadedGroups);
    }

    private Map<String, WorldOverrides> loadWorldOverrides(
            FileConfiguration configuration
    ) {

        Map<String, WorldOverrides> result =
                new LinkedHashMap<>();

        ConfigurationSection worldsSection =
                configuration.getConfigurationSection(WORLD_SECTION);

        if (worldsSection == null) {
            return result;
        }

        for (String worldName : worldsSection.getKeys(false)) {

            ConfigurationSection worldSection =
                    worldsSection.getConfigurationSection(worldName);

            if (worldSection == null) {
                continue;
            }

            String normalizedWorld = normalize(worldName);

            WorldOverrides overrides = new WorldOverrides();

            for (String groupName : worldSection.getKeys(false)) {

                ConfigurationSection groupSection =
                        worldSection.getConfigurationSection(groupName);

                if (groupSection == null) {
                    continue;
                }

                TabGroupProperties properties =
                        readProperties(groupSection);

                if (groupName.equalsIgnoreCase(DEFAULT_GROUP)) {

                    overrides.defaultProperties = properties;

                } else {

                    overrides.groupProperties.put(
                            normalize(groupName),
                            properties
                    );
                }
            }

            result.put(normalizedWorld, overrides);
        }

        return result;
    }

    private Map<String, TabGroupProperties> buildWorldOverrides(
            String groupName,
            Map<String, WorldOverrides> worldOverrides
    ) {

        Map<String, TabGroupProperties> result =
                new LinkedHashMap<>();

        String normalizedGroup = normalize(groupName);

        for (Map.Entry<String, WorldOverrides> entry
                : worldOverrides.entrySet()) {

            WorldOverrides world = entry.getValue();

            TabGroupProperties properties = world.defaultProperties;

            TabGroupProperties groupProperties =
                    world.groupProperties.get(normalizedGroup);

            if (groupProperties != null) {

                properties = properties == null
                        ? groupProperties
                        : properties.merge(groupProperties);
            }

            if (properties != null) {
                result.put(entry.getKey(), properties);
            }
        }

        return result;
    }

    private TabGroupProperties readProperties(
            ConfigurationSection section
    ) {

        return new TabGroupProperties(
                section.getString("tabprefix"),
                section.getString("tabsuffix"),
                section.getString("customtabname"),
                section.getString("tagprefix"),
                section.getString("tagsuffix")
        );
    }

    private String normalize(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static final class WorldOverrides {

        private TabGroupProperties defaultProperties;

        private final Map<String, TabGroupProperties> groupProperties =
                new LinkedHashMap<>();
    }
}
