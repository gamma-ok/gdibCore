package me.gdib.core.modules.tab.group.manager;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import me.gdib.core.modules.tab.group.loader.TabGroupLoader;
import me.gdib.core.modules.tab.group.model.TabGroup;

public final class TabGroupManager {

    private final TabGroupLoader loader;
    private Map<String, TabGroup> groups = Collections.emptyMap();

    public TabGroupManager(TabGroupLoader loader) {
        this.loader = Objects.requireNonNull(
                loader, "TabGroupLoader cannot be null"
        );
    }

    public void load() {
        groups = createNormalizedMap(loader.load());
    }

    public void reload() {
        load();
    }

    public void unload() {
        groups = Collections.emptyMap();
    }

    public TabGroup getGroup(String name) {
        if (name == null) {
            return null;
        }

        return groups.get(normalize(name));
    }

    public TabGroup getDefaultGroup() {
        return getGroup("_DEFAULT_");
    }

    public boolean exists(String name) {
        return getGroup(name) != null;
    }

    public Map<String, TabGroup> getGroups() {
        return groups;
    }

    public int getGroupCount() {
        return groups.size();
    }

    private Map<String, TabGroup> createNormalizedMap(
            Map<String, TabGroup> source
    ) {
        Map<String, TabGroup> normalized = new LinkedHashMap<>();

        for (Map.Entry<String, TabGroup> entry : source.entrySet()) {
            normalized.put(
                    normalize(entry.getKey()),
                    entry.getValue()
            );
        }

        return Collections.unmodifiableMap(normalized);
    }

    private String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
