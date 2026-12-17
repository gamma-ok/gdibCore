package me.gdib.core.modules.clans.model;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

/** Immutable runtime definition of a clan rank. */
public final class ClanRank {
    private final String id;
    private final String displayName;
    private final int ladderPosition;
    private final boolean defaultRank;
    private final Set<String> permissions;

    public ClanRank(String id, String displayName, int ladderPosition, boolean defaultRank,
            Set<String> permissions) {
        if (id == null || id.trim().isEmpty())
            throw new IllegalArgumentException("Rank id cannot be empty");
        this.id = id.trim().toLowerCase(java.util.Locale.ROOT);
        this.displayName = Objects.requireNonNull(displayName, "Rank display name cannot be null");
        if (displayName.trim().isEmpty())
            throw new IllegalArgumentException("Rank display name cannot be empty: " + id);
        this.ladderPosition = ladderPosition;
        this.defaultRank = defaultRank;
        if (permissions == null || permissions.isEmpty())
            throw new IllegalArgumentException("Rank must define at least one permission: " + id);
        java.util.LinkedHashSet<String> normalized = new java.util.LinkedHashSet<>();
        for (String permission : permissions) {
            if (permission == null || permission.trim().isEmpty())
                throw new IllegalArgumentException("Rank contains an empty permission: " + id);
            String value = permission.trim().toUpperCase(java.util.Locale.ROOT);
            if (!"ALL".equals(value)) {
                try {
                    ClanPermission.valueOf(value);
                } catch (IllegalArgumentException exception) {
                    throw new IllegalArgumentException("Unknown clan permission '" + value + "' in rank " + id,
                            exception);
                }
            }
            normalized.add(value);
        }
        this.permissions = Collections.unmodifiableSet(normalized);
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public int getLadderPosition() { return ladderPosition; }
    public boolean isDefaultRank() { return defaultRank; }
    public Set<String> getPermissions() { return permissions; }

    public boolean hasPermission(ClanPermission permission) {
        Objects.requireNonNull(permission, "Permission cannot be null");
        return permissions.contains("ALL") || permissions.contains(permission.name());
    }

    public boolean isHigherThan(ClanRank other) {
        return other != null && ladderPosition > other.ladderPosition;
    }
}
