package me.gdib.core.modules.combat.api;

import java.util.UUID;
import org.bukkit.entity.Player;

/** Public combat-state API for Combat and dependent gdibCore modules. */
public interface CombatService {

    /** Starts or renews the configured combat timer, including permission rules. */
    boolean tag(Player player);

    /** Starts or renews a disconnected player's combat timer using the duration captured at logout. */
    boolean tag(UUID playerId, double durationSeconds);

    /** Returns the configured duration of the active combat timer, or zero when none exists. */
    double getDurationSeconds(UUID playerId);

    boolean isInCombat(Player player);
    boolean isInCombat(UUID playerId);

    long getRemainingSeconds(Player player);
    long getRemainingSeconds(UUID playerId);

    /** Cancels the combat timer and immediately clears the combat state. */
    boolean reset(Player player);
    boolean reset(UUID playerId);
}
