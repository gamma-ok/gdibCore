package me.gdib.core.utilities.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import me.gdib.core.utilities.service.GodState;

/** Cancels damage while a player has temporary god mode enabled. */
public final class GodModeListener implements Listener {
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void onDamage(EntityDamageEvent event) {
        if(event.getEntity() instanceof Player && GodState.isGod((Player)event.getEntity())) event.setCancelled(true);
    }
}
