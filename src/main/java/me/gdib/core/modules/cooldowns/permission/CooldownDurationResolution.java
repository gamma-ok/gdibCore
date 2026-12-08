package me.gdib.core.modules.cooldowns.permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable explanation of the duration selected for one player and cooldown. */
public final class CooldownDurationResolution {

    private final String cooldownId;
    private final double durationSeconds;
    private final List<String> matchedPermissionRules;

    public CooldownDurationResolution(String cooldownId, double durationSeconds,
            List<String> matchedPermissionRules) {
        if (cooldownId == null || cooldownId.trim().isEmpty()) {
            throw new IllegalArgumentException("Cooldown ID cannot be empty");
        }
        if (Double.isNaN(durationSeconds) || Double.isInfinite(durationSeconds) || durationSeconds < 0.0D) {
            throw new IllegalArgumentException("Duration must be finite and non-negative");
        }
        this.cooldownId = cooldownId;
        this.durationSeconds = durationSeconds;
        this.matchedPermissionRules = Collections.unmodifiableList(
                new ArrayList<>(matchedPermissionRules));
    }

    public String getCooldownId() {
        return cooldownId;
    }

    public double getDurationSeconds() {
        return durationSeconds;
    }

    public List<String> getMatchedPermissionRules() {
        return matchedPermissionRules;
    }

    public boolean hasPermissionOverride() {
        return !matchedPermissionRules.isEmpty();
    }
}
