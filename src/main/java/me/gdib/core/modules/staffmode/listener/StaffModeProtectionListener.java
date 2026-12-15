package me.gdib.core.modules.staffmode.listener;

import java.util.Collections;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import me.gdib.core.modules.staffmode.service.StaffItemManager;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.staffmode.service.StaffFreezeService;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.staffmode.service.StaffVanishService;

/** Handles movement, damage and item-use restrictions for frozen, vanished and staff-mode players. */
public final class StaffModeProtectionListener implements Listener {
    private final StaffModeService staff;
    private final StaffVanishService vanish;
    private final StaffFreezeService freeze;
    private final StaffItemManager items;
    private final MessageManager messages;

    public StaffModeProtectionListener(StaffModeService staff, StaffVanishService vanish,
            StaffFreezeService freeze, StaffItemManager items, MessageManager messages) {
        this.staff = staff;
        this.vanish = vanish;
        this.freeze = freeze;
        this.items = items;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!freeze.isFrozen(e.getPlayer()) || e.getTo() == null)
            return;
        Location from = freeze.getFrozenLocation(e.getPlayer()), to = e.getTo();
        if (from == null)
            return;
        if (!from.getWorld().equals(to.getWorld()) || Math.abs(from.getX() - to.getX()) > 0.0001
                || Math.abs(from.getY() - to.getY()) > 0.0001 || Math.abs(from.getZ() - to.getZ()) > 0.0001) {
            Location fixed = from.clone();
            fixed.setYaw(to.getYaw());
            fixed.setPitch(to.getPitch());
            e.setTo(fixed);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player && freeze.isFrozen((Player) e.getEntity()))
            e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent) {
            EntityDamageByEntityEvent damage = (EntityDamageByEntityEvent) e;
            Player attacker = resolvePlayer(damage.getDamager());
            if (attacker != null && freeze.isFrozen(attacker))
                damage.setCancelled(true);
            if (attacker != null) {
                boolean staffModeAttackAllowed = staff.isInStaffMode(attacker)
                        && attacker.hasPermission("gdib.staffmode.attack");
                if (vanish.isVanished(attacker) && !staffModeAttackAllowed) {
                    damage.setCancelled(true);
                    messages.send(attacker, "vanish.blocked-action", Collections.<String, String>emptyMap());
                } else if (staff.isInStaffMode(attacker) && !staffModeAttackAllowed) {
                    damage.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player))
            return;
        Player shooter = (Player) e.getEntity().getShooter();
        if (freeze.isFrozen(shooter)) {
            e.setCancelled(true);
            return;
        }
        boolean staffModeAttackAllowed = staff.isInStaffMode(shooter)
                && shooter.hasPermission("gdib.staffmode.attack");
        if (vanish.isVanished(shooter) && !staffModeAttackAllowed) {
            e.setCancelled(true);
            messages.send(shooter, "vanish.blocked-action", Collections.<String, String>emptyMap());
            return;
        }
        if (staff.isInStaffMode(shooter) && !staffModeAttackAllowed)
            e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        if (freeze.isFrozen(e.getPlayer()))
            e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(PlayerPickupItemEvent e) {
        Player player = e.getPlayer();
        if (freeze.isFrozen(player)) {
            e.setCancelled(true);
            return;
        }
        if (!staff.isInStaffMode(player))
            return;
        if (!player.hasPermission("gdib.staffmode.creative")) {
            e.setCancelled(true);
            return;
        }
        if (items.isStaffItem(e.getItem().getItemStack()))
            e.setCancelled(true);
    }

    private Player resolvePlayer(Entity entity) {
        if (entity instanceof Player)
            return (Player) entity;
        if (entity instanceof Projectile && ((Projectile) entity).getShooter() instanceof Player)
            return (Player) ((Projectile) entity).getShooter();
        return null;
    }
}
