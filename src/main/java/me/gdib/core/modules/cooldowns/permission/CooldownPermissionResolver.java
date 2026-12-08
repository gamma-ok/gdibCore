package me.gdib.core.modules.cooldowns.permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.modules.cooldowns.config.CooldownsConfig;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig.CooldownDefinition;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig.PermissionDuration;

/**
 * Resolves the effective duration of a cooldown for a player.
 *
 * The configured default is always a candidate. Every matching permission
 * rule is also a candidate, and the shortest duration wins.
 */
public final class CooldownPermissionResolver {

    private final Map<String, CooldownDefinition> definitions;

    public CooldownPermissionResolver(CooldownsConfig configuration) {
        Objects.requireNonNull(configuration, "Cooldowns configuration cannot be null");
        this.definitions = configuration.getCooldowns();
    }

    public CooldownDurationResolution resolve(Player player, String cooldownId) {
        Objects.requireNonNull(player, "Player cannot be null");
        if (cooldownId == null || cooldownId.trim().isEmpty()) {
            throw new IllegalArgumentException("Cooldown ID cannot be null or empty");
        }

        String id = cooldownId.trim().toLowerCase(Locale.ROOT);
        CooldownDefinition definition = definitions.get(id);
        if (definition == null) {
            throw new IllegalArgumentException("Unknown cooldown: " + id);
        }
        if (!definition.isEnabled()) {
            throw new IllegalStateException("Cooldown is disabled: " + id);
        }

        double effectiveDuration = definition.getDurationSeconds();
        List<String> matchedRules = new ArrayList<>();

        for (Map.Entry<String, PermissionDuration> entry : definition.getPermissions().entrySet()) {
            PermissionDuration rule = entry.getValue();
            if (player.hasPermission(rule.getPermission())) {
                matchedRules.add(entry.getKey());
                effectiveDuration = Math.min(effectiveDuration, rule.getDurationSeconds());
            }
        }

        return new CooldownDurationResolution(id, effectiveDuration, matchedRules);
    }
}
