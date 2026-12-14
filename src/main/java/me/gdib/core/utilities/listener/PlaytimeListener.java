package me.gdib.core.utilities.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import me.gdib.core.utilities.service.PlaytimeService;

public final class PlaytimeListener implements Listener {
    private final PlaytimeService playtime;

    public PlaytimeListener(PlaytimeService playtime) {
        this.playtime = playtime;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        playtime.onJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        playtime.onQuit(event.getPlayer());
    }
}
