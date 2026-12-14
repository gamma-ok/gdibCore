package me.gdib.core.utilities.listener;

import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;

/** Disables vanilla death announcements so gdibCore can own death-message presentation. */
public final class DeathMessageRuleListener implements Listener {
    public void apply(World world) {
        if (world != null) world.setGameRuleValue("showDeathMessages", "false");
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        apply(event.getWorld());
    }
}
