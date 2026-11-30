package me.gdib.core.modules.tab.group.config;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.kernel.ModuleContext;

public final class TabGroupConfig {

    private static final String FILE_NAME = "modules/tab/groups.yml";

    private final ConfigManager configManager;
    private FileConfiguration configuration;

    public TabGroupConfig(ModuleContext context) {

        Objects.requireNonNull(context, "ModuleContext cannot be null");

        this.configManager = context.getService(ConfigManager.class);

        load();
    }

    public void load() {

        configuration = Objects.requireNonNull(
                configManager.loadConfig(FILE_NAME),
                "Could not load groups.yml"
        );
    }

    public void reload() {

        configManager.reloadConfig(FILE_NAME);

        configuration = Objects.requireNonNull(
                configManager.getConfig(FILE_NAME),
                "Could not reload groups.yml"
        );
    }

    public void save() {
        configManager.saveConfig(FILE_NAME);
    }

    public void unload() {

        if (!configManager.isLoaded(FILE_NAME)) {
            return;
        }

        configManager.saveConfig(FILE_NAME);
        configManager.unloadConfig(FILE_NAME);

        configuration = null;
    }

    public FileConfiguration getConfiguration() {

        if (configuration == null) {
            throw new IllegalStateException(
                    "Groups configuration is not loaded."
            );
        }

        return configuration;
    }

    public String getFileName() {
        return FILE_NAME;
    }
}
