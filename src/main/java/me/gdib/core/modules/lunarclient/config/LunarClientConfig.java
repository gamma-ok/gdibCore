package me.gdib.core.modules.lunarclient.config;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.lunarclient.nametag.NametagLine;

/**
 * Reads module-specific settings from modules/lunar-client/config.yml.
 * Migrates the previous root config.yml section on first creation.
 */
public final class LunarClientConfig {
    private final FileConfiguration configuration;

    public LunarClientConfig(ModuleContext context, CoreConfig coreConfig) {
        Objects.requireNonNull(context, "ModuleContext cannot be null");
        Objects.requireNonNull(coreConfig, "CoreConfig cannot be null");

        String fileName = context.getModuleConfig().getFileName();
        File destination = new File(context.getPlugin().getDataFolder(), fileName);
        boolean existedBeforeLoad = destination.isFile();

        this.configuration = context.getModuleConfig().getConfig();

        if (!existedBeforeLoad) {
            migrateLegacyConfiguration(coreConfig);
            context.getModuleConfig().save();
        }
    }

    private void migrateLegacyConfiguration(CoreConfig coreConfig) {
        FileConfiguration legacy = coreConfig.getConfiguration();
        if (!legacy.isConfigurationSection("lunar-client")) {
            return;
        }

        String old = "lunar-client.";
        configuration.set("beam", legacy.getBoolean(old + "beam", true));
        configuration.set("team-viewer", legacy.getBoolean(old + "team-viewer", true));
        configuration.set("waypoints", legacy.getBoolean(old + "waypoints", true));
        configuration.set("nametag.enabled", legacy.getBoolean(old + "nametag.enabled", true));

        if (legacy.isList(old + "nametag.format")) {
            configuration.set("nametag.format", legacy.getList(old + "nametag.format"));
        }

        // ally-viewer was intentionally removed; team and ally presentation
        // will be handled together by the Team Viewer integration.
        configuration.set("team-viewer", legacy.getBoolean(old + "team-viewer", true));
        configuration.set("ally-viewer", null);

        // Remove the old location so the module-specific file becomes the
        // single source of truth for Lunar Client settings.
        legacy.set("lunar-client", null);
        coreConfig.save();
    }

    public boolean isBeamEnabled() {
        return configuration.getBoolean("beam", true);
    }

    public boolean isTeamViewerEnabled() {
        return configuration.getBoolean("team-viewer", true);
    }

    public boolean isWaypointsEnabled() {
        return configuration.getBoolean("waypoints", true);
    }

    public boolean isNametagEnabled() {
        return configuration.getBoolean("nametag.enabled", true);
    }

    public List<NametagLine> getNametagLines() {
        List<NametagLine> lines = new ArrayList<>();
        List<Map<?, ?>> entries = configuration.getMapList("nametag.format");
        for (Map<?, ?> entry : entries) {
            Object rawText = entry.get("text");
            if (!(rawText instanceof String) || ((String) rawText).trim().isEmpty()) {
                continue;
            }

            List<String> conditions = new ArrayList<>();
            Object rawCondition = entry.get("condition");
            if (rawCondition instanceof String) {
                conditions.add(((String) rawCondition).trim());
            } else if (rawCondition instanceof List<?>) {
                for (Object value : (List<?>) rawCondition) {
                    if (value instanceof String && !((String) value).trim().isEmpty()) {
                        conditions.add(((String) value).trim());
                    }
                }
            } else if (rawCondition instanceof Map<?, ?>) {
                for (Map.Entry<?, ?> condition : ((Map<?, ?>) rawCondition).entrySet()) {
                    if (Boolean.TRUE.equals(condition.getValue())) {
                        conditions.add(String.valueOf(condition.getKey()));
                    }
                }
            }
            lines.add(new NametagLine((String) rawText, conditions));
        }
        return Collections.unmodifiableList(lines);
    }

    public FileConfiguration getConfiguration() {
        return configuration;
    }
}
