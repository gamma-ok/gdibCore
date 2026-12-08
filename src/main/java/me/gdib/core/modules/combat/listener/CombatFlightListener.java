package me.gdib.core.modules.combat.listener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;

import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.config.CombatConfig;

/** Controls flight restrictions during combat and restores only previously available flight. */
public final class CombatFlightListener implements Listener {
    public static final String BYPASS_FLIGHT_PERMISSION = "gdib.combat.bypass.flight";
    private static final long FORCED_LANDING_PROTECTION_MS = 10000L;

    private final CombatConfig config;
    private final CombatService combat;
    private final Map<UUID, FlightState> previousFlight = new HashMap<>();
    private final Map<UUID, Long> forcedLandingUntil = new HashMap<>();

    public CombatFlightListener(CombatConfig config, CombatService combat) {
        if (config == null || combat == null) throw new IllegalArgumentException("Combat flight dependencies are required");
        this.config = config;
        this.combat = combat;
    }

    /** Called after a combat timer starts or renews. */
    public void onCombatTagged(Player player) {
        if (!config.isFlightEnabled() || player == null || !player.isOnline()
                || isFlightExempt(player)) return;
        UUID id = player.getUniqueId();
        previousFlight.putIfAbsent(id, new FlightState(player.getAllowFlight(), player.isFlying()));

        if (player.isFlying()) {
            player.setFallDistance(0.0F);
            if (config.isFallDamageProtectionEnabled())
                forcedLandingUntil.put(id, System.currentTimeMillis() + FORCED_LANDING_PROTECTION_MS);
            player.setFlying(false);
        }
        if (player.getAllowFlight()) player.setAllowFlight(false);
    }

    /** Called when the combat timer ends or is administratively reset. */
    public void onCombatEnded(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        FlightState state = previousFlight.remove(id);
        if (state == null || !player.isOnline() || combat.isInCombat(player)) return;

        if (!config.isRestoreFlightAfterCombatEnabled()) return;
        if (!state.allowFlight || isFlightExempt(player)) return;

        player.setAllowFlight(true);
        if (state.flying && player.getGameMode() != GameMode.CREATIVE
                && player.getGameMode() != GameMode.SPECTATOR) {
            player.setFlying(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onToggleFlight(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (!config.isFlightEnabled() || !combat.isInCombat(player) || isFlightExempt(player)) return;
        event.setCancelled(true);
        if (player.isFlying()) player.setFlying(false);
        if (player.getAllowFlight()) player.setAllowFlight(false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPearlTeleport(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL)
            forcedLandingUntil.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (!config.isFallDamageProtectionEnabled() || event.getCause() != EntityDamageEvent.DamageCause.FALL
                || !(event.getEntity() instanceof Player)) return;
        UUID id = event.getEntity().getUniqueId();
        Long until = forcedLandingUntil.get(id);
        if (until == null) return;
        if (until >= System.currentTimeMillis()) event.setCancelled(true);
        forcedLandingUntil.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        previousFlight.remove(id);
        forcedLandingUntil.remove(id);
    }

    private boolean isFlightExempt(Player player) {
        return player.hasPermission(BYPASS_FLIGHT_PERMISSION)
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR;
    }

    public void shutdown() {
        previousFlight.clear();
        forcedLandingUntil.clear();
    }

    private static final class FlightState {
        private final boolean allowFlight;
        private final boolean flying;
        private FlightState(boolean allowFlight, boolean flying) {
            this.allowFlight = allowFlight;
            this.flying = flying;
        }
    }
}
