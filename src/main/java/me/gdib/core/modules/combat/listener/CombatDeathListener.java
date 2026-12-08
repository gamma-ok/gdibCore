package me.gdib.core.modules.combat.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.config.CombatConfig;

/** Handles combat cleanup on death and the optional killer cooldown reset. */
public final class CombatDeathListener implements Listener {
    private final CombatService combat;
    private final CombatConfig config;

    public CombatDeathListener(CombatService combat, CombatConfig config) {
        if (combat == null || config == null) throw new IllegalArgumentException("Combat dependencies are required");
        this.combat = combat;
        this.config = config;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        // A dead player never remains in combat.
        combat.reset(event.getEntity());

        // Optional rule: the killer's combat timer is cleared after a player kill.
        Player killer = event.getEntity().getKiller();
        if (config.isRemoveCombatOnKillEnabled() && killer != null) {
            combat.reset(killer);
        }
    }
}
