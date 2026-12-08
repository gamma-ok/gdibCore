package me.gdib.core.modules.scoreboard.listener;

import java.util.Objects;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.scoreboard.ScoreboardModule;

public final class ScoreboardListener implements Listener {

    private final ScoreboardModule module;
    private final ModuleContext context;

    public ScoreboardListener(ScoreboardModule module, ModuleContext context) {
        this.module = Objects.requireNonNull(module, "Scoreboard module cannot be null");
        this.context = Objects.requireNonNull(context, "Module context cannot be null");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        context.runLater(() -> module.show(player), 1L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        module.remove(event.getPlayer());
    }
}
