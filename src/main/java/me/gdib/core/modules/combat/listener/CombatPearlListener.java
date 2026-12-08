package me.gdib.core.modules.combat.listener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import me.gdib.core.modules.combat.config.CombatConfig;
import me.gdib.core.modules.combat.tagging.CombatImpactResolver;

/** Tags a pearl user only when the pearl's resulting fall damage is actually applied. */
public final class CombatPearlListener implements Listener {
    private static final long PEARL_DAMAGE_WINDOW_MS = 12000L;
    private final CombatConfig config;
    private final CombatImpactResolver impacts;
    private final Map<UUID, Long> pendingPearlFall = new HashMap<>();

    public CombatPearlListener(CombatConfig config, CombatImpactResolver impacts) {
        if (config == null || impacts == null) throw new IllegalArgumentException("Combat pearl dependencies are required");
        this.config = config;
        this.impacts = impacts;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPearlTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL) return;
        pendingPearlFall.put(event.getPlayer().getUniqueId(), System.currentTimeMillis() + PEARL_DAMAGE_WINDOW_MS);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player) || event.getCause() != EntityDamageEvent.DamageCause.FALL
                || event.getFinalDamage() <= 0.0D) return;
        Player player = (Player) event.getEntity();
        UUID id = player.getUniqueId();
        Long expiry = pendingPearlFall.get(id);
        if (expiry == null) return;
        pendingPearlFall.remove(id);
        if (expiry >= System.currentTimeMillis()) impacts.selfImpact(player, config.isSelfEnderPearlEnabled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        pendingPearlFall.remove(event.getPlayer().getUniqueId());
    }

    public void shutdown() {
        pendingPearlFall.clear();
    }
}
