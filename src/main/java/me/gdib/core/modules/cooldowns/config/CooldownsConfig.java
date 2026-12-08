package me.gdib.core.modules.cooldowns.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Validated cooldown definitions. Runtime timer behavior is implemented in a later stage. */
public final class CooldownsConfig {

    private final Map<String, CooldownDefinition> cooldowns;

    private CooldownsConfig(Map<String, CooldownDefinition> cooldowns) {
        this.cooldowns = Collections.unmodifiableMap(cooldowns);
    }

    public static CooldownsConfig load(FileConfiguration yaml, java.util.function.Consumer<String> warning) {
        Objects.requireNonNull(yaml, "Cooldowns configuration cannot be null");
        Objects.requireNonNull(warning, "Warning consumer cannot be null");
        ConfigurationSection root = yaml.getConfigurationSection("cooldowns");
        if (root == null) {
            throw new IllegalArgumentException("Missing required 'cooldowns' section");
        }

        Map<String, CooldownDefinition> valid = new LinkedHashMap<>();
        for (String rawId : root.getKeys(false)) {
            String id = rawId.toLowerCase(java.util.Locale.ROOT);
            if (!rawId.matches("[a-zA-Z0-9_-]+")) {
                warning.accept("Skipping cooldown with invalid identifier: " + rawId);
                continue;
            }
            ConfigurationSection section = root.getConfigurationSection(rawId);
            if (section == null) {
                warning.accept("Skipping cooldown '" + rawId + "': expected a configuration section");
                continue;
            }
            try {
                boolean enabled = section.getBoolean("enabled", true);
                double duration = section.getDouble("duration", -1.0D);
                if (duration < 0.0D || Double.isNaN(duration) || Double.isInfinite(duration)) {
                    throw new IllegalArgumentException("duration must be a finite non-negative number");
                }
                String display = section.getString("display");
                if (display == null || display.trim().isEmpty() || !display.contains("{time}")) {
                    throw new IllegalArgumentException("display must be non-empty and contain {time}");
                }

                Map<String, PermissionDuration> permissionRules = new LinkedHashMap<>();
                ConfigurationSection permissions = section.getConfigurationSection("permissions");
                if (permissions != null) {
                    for (String ruleId : permissions.getKeys(false)) {
                        ConfigurationSection rule = permissions.getConfigurationSection(ruleId);
                        if (rule == null) {
                            warning.accept("Ignoring malformed permission rule '" + ruleId + "' in cooldown '" + id + "'");
                            continue;
                        }
                        String permission = rule.getString("permission", "").trim();
                        double permissionDuration = rule.getDouble("duration", -1.0D);
                        if (permission.isEmpty() || permissionDuration < 0.0D
                                || Double.isNaN(permissionDuration) || Double.isInfinite(permissionDuration)) {
                            warning.accept("Ignoring invalid permission rule '" + ruleId + "' in cooldown '" + id + "'");
                            continue;
                        }
                        permissionRules.put(ruleId, new PermissionDuration(permission, permissionDuration));
                    }
                }
                valid.put(id, new CooldownDefinition(id, enabled, display, duration, permissionRules));
            } catch (RuntimeException exception) {
                warning.accept("Skipping invalid cooldown '" + id + "': " + exception.getMessage());
            }
        }
        return new CooldownsConfig(valid);
    }

    public Map<String, CooldownDefinition> getCooldowns() { return cooldowns; }

    public CooldownDefinition getCooldown(String id) {
        if (id == null) return null;
        return cooldowns.get(id.toLowerCase(java.util.Locale.ROOT));
    }

    public static final class CooldownDefinition {
        private final String id;
        private final boolean enabled;
        private final String display;
        private final double durationSeconds;
        private final Map<String, PermissionDuration> permissions;
        private CooldownDefinition(String id, boolean enabled, String display, double durationSeconds,
                Map<String, PermissionDuration> permissions) {
            this.id = id; this.enabled = enabled; this.display = display; this.durationSeconds = durationSeconds;
            this.permissions = Collections.unmodifiableMap(new LinkedHashMap<>(permissions));
        }
        public String getId() { return id; }
        public boolean isEnabled() { return enabled; }
        public String getDisplay() { return display; }
        public double getDurationSeconds() { return durationSeconds; }
        public Map<String, PermissionDuration> getPermissions() { return permissions; }
    }

    public static final class PermissionDuration {
        private final String permission;
        private final double durationSeconds;
        private PermissionDuration(String permission, double durationSeconds) {
            this.permission = permission; this.durationSeconds = durationSeconds;
        }
        public String getPermission() { return permission; }
        public double getDurationSeconds() { return durationSeconds; }
    }
}
