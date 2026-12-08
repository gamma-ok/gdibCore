package me.gdib.core.modules.combat.tagging;

import org.bukkit.entity.Player;

import me.gdib.core.modules.combat.config.CombatConfig;

/** Centralizes the rules for applying combat tags after a confirmed player impact. */
public final class CombatImpactResolver {
    private final CombatConfig config;
    private final CombatTagManager tags;

    public CombatImpactResolver(CombatConfig config, CombatTagManager tags) {
        if (config == null || tags == null) throw new IllegalArgumentException("Combat impact dependencies are required");
        this.config = config;
        this.tags = tags;
    }

    /** Applies a tag to both eligible participants, or a self tag for a confirmed self-impact. */
    public boolean playerImpact(Player owner, Player target, boolean selfImpactEnabled) {
        if (owner == null || target == null || !owner.isOnline() || !target.isOnline()) return false;
        if (owner.getUniqueId().equals(target.getUniqueId())) {
            return selfImpactEnabled && tags.tag(owner);
        }
        return config.isTagPlayers() && tags.tag(owner, target);
    }

    /** A harmful potion tags the thrower and each player it actually affects. */
    public boolean potionImpact(Player thrower, Player affected) {
        if (thrower == null || affected == null || !config.isTagPotions()) return false;
        if (thrower.getUniqueId().equals(affected.getUniqueId())) return tags.tag(thrower);
        return config.isTagPlayers() && tags.tag(thrower, affected);
    }

    public boolean selfImpact(Player player, boolean enabled) {
        return enabled && tags.tag(player);
    }
}
