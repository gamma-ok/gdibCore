package me.gdib.core.utilities.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import me.gdib.core.utilities.service.NicknameService;

/** Applies stored nicknames when players join. */
public final class NicknameListener implements Listener {
    private final NicknameService nicknames;

    public NicknameListener(NicknameService nicknames) {
        this.nicknames = nicknames;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        nicknames.onJoin(event.getPlayer());
    }
}
