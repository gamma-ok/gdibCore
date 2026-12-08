package me.gdib.core.modules.combat.tagging;

import java.util.Collections;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;

/** Coordinates combat tagging, per-player eligibility and first-entry notifications. */
public final class CombatTagManager {
    public static final String BYPASS_TAG_PERMISSION = "gdib.combat.bypass.tag";

    private final CombatService combatService;
    private final MessageManager messages;

    public CombatTagManager(CombatService combatService, MessageManager messages) {
        if (combatService == null || messages == null)
            throw new IllegalArgumentException("CombatService and MessageManager are required");
        this.combatService = combatService;
        this.messages = messages;
    }

    /**
     * Evaluates each participant independently. A Creative attacker does not receive a tag,
     * but a Survival victim can still receive one when a real damage event reaches this method.
     * A player's bypass permission only exempts that player; it does not suppress the other
     * eligible participant. Creative victims are excluded (vanilla Creative prevents damage).
     */
    public boolean tag(Player attacker, Player victim) {
        if (attacker == null || victim == null || attacker.equals(victim)) return false;
        if (!victim.isOnline() || victim.getGameMode() == GameMode.CREATIVE) return false;

        boolean attackerCanBeTagged = isEligible(attacker);
        boolean victimCanBeTagged = isEligible(victim);
        boolean attackerWasTagged = attackerCanBeTagged && combatService.isInCombat(attacker);
        boolean victimWasTagged = victimCanBeTagged && combatService.isInCombat(victim);

        boolean attackerTagged = attackerCanBeTagged && combatService.tag(attacker);
        boolean victimTagged = victimCanBeTagged && combatService.tag(victim);

        if (attackerTagged && !attackerWasTagged) {
            messages.send(attacker, "combat.tagger", Collections.singletonMap("player", victim.getName()));
        }
        if (victimTagged && !victimWasTagged) {
            messages.send(victim, "combat.tagged", Collections.singletonMap("player", attacker.getName()));
        }
        return attackerTagged || victimTagged;
    }

    /** Tags self-inflicted events without inventing an attacker identity. */
    public boolean tag(Player player) {
        if (!isEligible(player)) return false;
        return combatService.tag(player);
    }

    /** Eligibility is evaluated per player, never as a pair-wide condition. */
    public boolean isEligible(Player player) {
        return player != null && player.isOnline()
                && player.getGameMode() != GameMode.CREATIVE
                && !player.hasPermission(BYPASS_TAG_PERMISSION);
    }
}
