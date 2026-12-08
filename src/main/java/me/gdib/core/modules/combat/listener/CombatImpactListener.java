package me.gdib.core.modules.combat.listener;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;

import me.gdib.core.modules.combat.config.CombatConfig;
import me.gdib.core.modules.combat.tagging.CombatImpactResolver;

/**
 * Fallback resolver for 1.8 projectile collisions that do not produce a usable damage
 * event (for example because of invulnerability frames). It never tags on launch.
 * Fishing hooks are tracked between ticks because 1.8 has no reliable hit-entity field
 * on ProjectileHitEvent for the hook.
 */
public final class CombatImpactListener implements Listener {
    private static final double PLAYER_HALF_WIDTH = 0.30D;
    private static final double PLAYER_HEIGHT = 1.80D;
    private static final double HIT_MARGIN = 0.12D;
    private static final int MAX_HOOK_TICKS = 1200;

    private final Plugin plugin;
    private final CombatConfig config;
    private final CombatImpactResolver impacts;
    private final Set<UUID> projectilesWithDamageEvent = new HashSet<>();
    private final java.util.Map<UUID, HookTrack> hooks = new java.util.HashMap<>();
    private BukkitTask hookTask;

    public CombatImpactListener(Plugin plugin, CombatConfig config, CombatImpactResolver impacts) {
        if (plugin == null || config == null || impacts == null)
            throw new IllegalArgumentException("Combat impact dependencies are required");
        this.plugin = plugin;
        this.config = config;
        this.impacts = impacts;
    }

    /** Mark that Bukkit did emit a damage event for this projectile/player collision. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onProjectileDamageSeen(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Projectile)) return;
        final UUID projectileId = event.getDamager().getUniqueId();
        projectilesWithDamageEvent.add(projectileId);
        // Bound the marker lifetime if a fork does not emit ProjectileHitEvent.
        Bukkit.getScheduler().runTaskLater(plugin, () -> projectilesWithDamageEvent.remove(projectileId), 3L);
    }

    /**
     * ProjectileHitEvent is the fallback when the 1.8 server does not emit a damage
     * event. We wait one tick so an EntityDamageByEntityEvent from the same collision
     * can mark the projectile first. Cancelled PvP events are also marked, preventing
     * this fallback from bypassing WorldGuard or another protection plugin.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        if (!(projectile instanceof Arrow) && !(projectile instanceof Egg)
                && !(projectile instanceof Snowball) && !(projectile instanceof EnderPearl)) return;
        ProjectileSource source = projectile.getShooter();
        if (!(source instanceof Player)) return;

        final Player shooter = (Player) source;
        final Location impact = projectile.getLocation().clone();
        final UUID projectileId = projectile.getUniqueId();
        final boolean oldEnoughForSelfHit = projectile.getTicksLived() >= 5;
        final List<Player> candidates = findPlayersAtImpact(shooter, impact, oldEnoughForSelfHit);

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (projectilesWithDamageEvent.remove(projectileId)) return;
            for (Player candidate : candidates) {
                if (!candidate.isOnline() || !shooter.isOnline()) continue;
                if (candidate.getUniqueId().equals(shooter.getUniqueId())) {
                    if (projectile instanceof Arrow) impacts.selfImpact(shooter, config.isSelfBowEnabled());
                    else if (projectile instanceof Egg) impacts.selfImpact(shooter, config.isSelfEggEnabled());
                    else if (projectile instanceof Snowball) impacts.selfImpact(shooter, config.isSelfSnowballEnabled());
                    else if (projectile instanceof EnderPearl) impacts.selfImpact(shooter, config.isSelfEnderPearlEnabled());
                } else {
                    impacts.playerImpact(shooter, candidate, false);
                }
            }
        });
    }

    private List<Player> findPlayersAtImpact(Player shooter, Location impact, boolean includeShooter) {
        List<Player> result = new ArrayList<>();
        if (impact.getWorld() == null) return result;
        for (Player candidate : impact.getWorld().getPlayers()) {
            if (!candidate.isOnline()) continue;
            boolean self = candidate.getUniqueId().equals(shooter.getUniqueId());
            if (self && !includeShooter) continue;
            Location feet = candidate.getLocation();
            boolean inside = Math.abs(impact.getX() - feet.getX()) <= PLAYER_HALF_WIDTH + HIT_MARGIN
                    && Math.abs(impact.getZ() - feet.getZ()) <= PLAYER_HALF_WIDTH + HIT_MARGIN
                    && impact.getY() >= feet.getY() - HIT_MARGIN
                    && impact.getY() <= feet.getY() + PLAYER_HEIGHT + HIT_MARGIN;
            if (inside) result.add(candidate);
        }
        return result;
    }

    /** Start tracking a hook only; FISHING itself never applies a combat tag. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerFish(PlayerFishEvent event) {
        Player owner = event.getPlayer();
        Entity hook = event.getHook();
        if (event.getState() == PlayerFishEvent.State.FISHING) {
            if (hook != null) {
                hooks.put(hook.getUniqueId(), new HookTrack(owner, hook, hook.getLocation().clone()));
                ensureHookTask();
            }
            return;
        }
        // CAUGHT_ENTITY is a reel-in result in some 1.8 builds, not proof of the
        // instant the hook touched a player. The trajectory tracker handles contact.
        if (hook != null && (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY
                || event.getState() == PlayerFishEvent.State.CAUGHT_FISH
                || event.getState() == PlayerFishEvent.State.IN_GROUND
                || event.getState() == PlayerFishEvent.State.FAILED_ATTEMPT)) {
            hooks.remove(hook.getUniqueId());
            stopHookTaskIfEmpty();
        }
    }

    private void ensureHookTask() {
        if (hookTask == null) hookTask = Bukkit.getScheduler().runTaskTimer(plugin, this::trackHooks, 1L, 1L);
    }

    private void trackHooks() {
        for (java.util.Map.Entry<UUID, HookTrack> entry : new java.util.HashMap<>(hooks).entrySet()) {
            HookTrack track = entry.getValue();
            if (!track.owner.isOnline() || track.hook.isDead() || !track.hook.isValid()
                    || ++track.ageTicks > MAX_HOOK_TICKS) {
                hooks.remove(entry.getKey());
                continue;
            }
            Location current = track.hook.getLocation();
            Player hit = findHookIntersection(track, current);
            if (hit != null) {
                impacts.playerImpact(track.owner, hit, config.isSelfRodEnabled());
                hooks.remove(entry.getKey());
            } else {
                updateOwnerClearance(track, current);
                track.previous = current.clone();
            }
        }
        stopHookTaskIfEmpty();
    }

    private Player findHookIntersection(HookTrack track, Location current) {
        if (track.previous.getWorld() == null || current.getWorld() != track.previous.getWorld()) return null;
        Player nearest = null;
        double nearestT = Double.MAX_VALUE;
        for (Player candidate : current.getWorld().getPlayers()) {
            if (!candidate.isOnline()) continue;
            boolean self = candidate.getUniqueId().equals(track.owner.getUniqueId());
            if (self && !track.ownerCleared) continue;
            Location feet = candidate.getLocation();
            double t = segmentBox(track.previous, current, feet);
            if (t >= 0.0D && t < nearestT) {
                nearest = candidate;
                nearestT = t;
            }
        }
        return nearest;
    }

    private void updateOwnerClearance(HookTrack track, Location current) {
        if (track.ownerCleared || track.owner.getWorld() != current.getWorld()) return;
        Location feet = track.owner.getLocation();
        boolean inside = Math.abs(current.getX() - feet.getX()) <= PLAYER_HALF_WIDTH
                && Math.abs(current.getZ() - feet.getZ()) <= PLAYER_HALF_WIDTH
                && current.getY() >= feet.getY() - 0.05D
                && current.getY() <= feet.getY() + PLAYER_HEIGHT;
        if (!inside) track.ownerCleared = true;
    }

    private double segmentBox(Location start, Location end, Location feet) {
        double minX = feet.getX() - PLAYER_HALF_WIDTH - 0.12D;
        double maxX = feet.getX() + PLAYER_HALF_WIDTH + 0.12D;
        double minY = feet.getY() - 0.12D;
        double maxY = feet.getY() + PLAYER_HEIGHT + 0.12D;
        double minZ = feet.getZ() - PLAYER_HALF_WIDTH - 0.12D;
        double maxZ = feet.getZ() + PLAYER_HALF_WIDTH + 0.12D;
        double[] range = {0.0D, 1.0D};
        if (!clip(start.getX(), end.getX() - start.getX(), minX, maxX, range)) return -1.0D;
        if (!clip(start.getY(), end.getY() - start.getY(), minY, maxY, range)) return -1.0D;
        if (!clip(start.getZ(), end.getZ() - start.getZ(), minZ, maxZ, range)) return -1.0D;
        return range[0];
    }

    private boolean clip(double origin, double delta, double min, double max, double[] range) {
        if (Math.abs(delta) < 1.0E-9D) return origin >= min && origin <= max;
        double a = (min - origin) / delta;
        double b = (max - origin) / delta;
        if (a > b) { double swap = a; a = b; b = swap; }
        range[0] = Math.max(range[0], a);
        range[1] = Math.min(range[1], b);
        return range[0] <= range[1] && range[1] >= 0.0D && range[0] <= 1.0D;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        hooks.entrySet().removeIf(entry -> entry.getValue().owner.getUniqueId().equals(id));
        stopHookTaskIfEmpty();
    }

    private void stopHookTaskIfEmpty() {
        if (hooks.isEmpty() && hookTask != null) {
            hookTask.cancel();
            hookTask = null;
        }
    }

    public void shutdown() {
        hooks.clear();
        projectilesWithDamageEvent.clear();
        if (hookTask != null) {
            hookTask.cancel();
            hookTask = null;
        }
    }

    private static final class HookTrack {
        private final Player owner;
        private final Entity hook;
        private Location previous;
        private int ageTicks;
        private boolean ownerCleared;
        private HookTrack(Player owner, Entity hook, Location previous) {
            this.owner = owner;
            this.hook = hook;
            this.previous = previous;
        }
    }
}
