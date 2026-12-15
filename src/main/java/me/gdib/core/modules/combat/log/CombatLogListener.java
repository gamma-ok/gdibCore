package me.gdib.core.modules.combat.log;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.config.CombatConfig;

/** Bukkit event adapter for the CombatLog session lifecycle. */
public final class CombatLogListener implements Listener {
    private final CombatLogSessionManager sessionManager;

    public CombatLogListener(ModuleContext context, Plugin plugin, CombatService combat, CombatConfig config,
            MessageManager messages) {
        this.sessionManager = new CombatLogSessionManager(context, plugin, combat, config, messages);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        sessionManager.handleQuit(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        sessionManager.handleJoin(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCombatLoggerRespawn(PlayerRespawnEvent event) {
        sessionManager.handleRespawn(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLoggerDamaged(EntityDamageEvent event) {
        sessionManager.handleLoggerDamaged(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLoggerAttack(EntityDamageByEntityEvent event) {
        sessionManager.handleLoggerAttack(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLoggerDeath(EntityDeathEvent event) {
        sessionManager.handleLoggerDeath(event);
    }

    public void shutdown() {
        sessionManager.shutdown();
    }
}
