package me.gdib.core.modules.tab.group.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class TabGroup {

    private final String name;
    private final String permission;
    private final int priority;
    private final TabGroupProperties properties;
    private final Map<String, TabGroupProperties> worldOverrides;

    public TabGroup(
            String name,
            String permission,
            int priority,
            TabGroupProperties properties,
            Map<String, TabGroupProperties> worldOverrides
    ) {
        this.name = Objects.requireNonNull(name, "name");
        this.permission = permission;
        this.priority = priority;
        this.properties = Objects.requireNonNull(
                properties,
                "properties"
        );

        Map<String, TabGroupProperties> copy = new LinkedHashMap<>();

        if (worldOverrides != null) {
            for (Map.Entry<String, TabGroupProperties> entry
                    : worldOverrides.entrySet()) {

                if (entry.getKey() != null && entry.getValue() != null) {
                    copy.put(
                            entry.getKey().toLowerCase(java.util.Locale.ROOT),
                            entry.getValue()
                    );
                }
            }
        }

        this.worldOverrides = Collections.unmodifiableMap(copy);
    }

    public String getName() {
        return name;
    }

    public String getPermission() {
        return permission;
    }

    public int getPriority() {
        return priority;
    }

    public TabGroupProperties getProperties() {
        return properties;
    }

    public Map<String, TabGroupProperties> getWorldOverrides() {
        return worldOverrides;
    }

    public TabGroupProperties getPropertiesForWorld(String worldName) {
        if (worldName == null) {
            return properties;
        }

        TabGroupProperties override = worldOverrides.get(
                worldName.toLowerCase(java.util.Locale.ROOT)
        );

        return override == null
                ? properties
                : properties.merge(override);
    }

    public boolean hasPermission() {
        return permission != null && !permission.trim().isEmpty();
    }
}
