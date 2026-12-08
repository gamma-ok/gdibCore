package me.gdib.core.modules.cooldowns.listener;

import org.bukkit.Material;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.ProjectileSource;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.cooldowns.service.CooldownService;

/** Handles player actions which start or are restricted by configured cooldowns. */
public final class CooldownActionListener implements Listener {
    private static final String APPLE = "apple";
    private static final String GAPPLE = "gapple";
    private static final String ENDER_PEARL = "enderpearl";
    private static final String ROD = "rod";
    private static final String SELF_BOW = "self-bow";

    private final CooldownService cooldowns;
    private final MessageManager messages;

    public CooldownActionListener(CooldownService cooldowns, MessageManager messages) {
        if (cooldowns == null || messages == null)
            throw new IllegalArgumentException("Cooldown action dependencies are required");
        this.cooldowns = cooldowns;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsumePre(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.GOLDEN_APPLE)
            return;
        String id = item.getDurability() == 1 ? GAPPLE : APPLE;
        if (blockIfActive(event.getPlayer(), id))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.GOLDEN_APPLE)
            return;
        start(event.getPlayer(), item.getDurability() == 1 ? GAPPLE : APPLE);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPearlUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
            return;
        ItemStack item = event.getItem();
        if (item == null)
            return;
        if (item.getType() == Material.ENDER_PEARL && blockIfActive(event.getPlayer(), ENDER_PEARL)) {
            // Deny the item use explicitly as well as cancelling the interaction.
            // On legacy 1.8 implementations this prevents the item-use path from
            // proceeding to pearl creation whenever the interaction event is honored.
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
            event.setCancelled(true);
            return;
        }
        if (item.getType() == Material.GOLDEN_APPLE) {
            String id = item.getDurability() == 1 ? GAPPLE : APPLE;
            if (blockIfActive(event.getPlayer(), id)) {
                event.setCancelled(true);
                return;
            }
        }
        if (item.getType() == Material.FISHING_ROD && blockIfActive(event.getPlayer(), ROD))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPearlLaunchPre(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof EnderPearl))
            return;
        ProjectileSource source = event.getEntity().getShooter();
        if (!(source instanceof Player))
            return;
        Player player = (Player) source;
        if (!blockIfActive(player, ENDER_PEARL))
            return;

        // In legacy 1.8 the pearl stack may already be decremented by the time
        // ProjectileLaunchEvent is raised. Cancelling the projectile alone can
        // therefore consume the item. Restore exactly one pearl as a fallback.
        event.setCancelled(true);
        refundPearl(player);
    }

    private void refundPearl(Player player) {
        if (player == null || !player.isOnline())
            return;
        java.util.Map<Integer, ItemStack> overflow = player.getInventory()
                .addItem(new ItemStack(Material.ENDER_PEARL, 1));
        for (ItemStack leftover : overflow.values()) {
            if (leftover != null && leftover.getAmount() > 0)
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPearlLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof EnderPearl))
            return;
        ProjectileSource source = event.getEntity().getShooter();
        if (source instanceof Player)
            start((Player) source, ENDER_PEARL);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBowInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
            return;
        ItemStack item = event.getItem();
        if (item != null && item.getType() == Material.BOW && blockIfActive(event.getPlayer(), SELF_BOW))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBowShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player))
            return;
        if (blockIfActive((Player) event.getEntity(), SELF_BOW))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFishPre(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.FISHING && blockIfActive(event.getPlayer(), ROD))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.FISHING || event.getHook() == null)
            return;
        start(event.getPlayer(), ROD);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Projectile) || !(event.getEntity() instanceof Player))
            return;
        Projectile projectile = (Projectile) event.getDamager();
        ProjectileSource source = projectile.getShooter();
        if (!(source instanceof Player))
            return;
        Player shooter = (Player) source;
        Player victim = (Player) event.getEntity();
        if (projectile instanceof Arrow && shooter.getUniqueId().equals(victim.getUniqueId())) {
            start(shooter, SELF_BOW);
        }
    }

    private boolean blockIfActive(Player player, String id) {
        if (!cooldowns.hasActive(player.getUniqueId(), id))
            return false;
        long remaining = cooldowns.getRemainingSeconds(player.getUniqueId(), id);
        String template = messages.get("cooldowns.active");
        if (template.startsWith("&cMissing message:")) {
            messages.send(player, "&cYou must wait another &e" + remaining + "s&c before using this action.");
        } else {
            messages.send(player, "cooldowns.active", java.util.Collections.singletonMap("time", Long.toString(remaining)));
        }
        return true;
    }

    private void start(Player player, String id) {
        if (player == null || !player.isOnline())
            return;
        try {
            cooldowns.startConfigured(player, id);
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // A missing/disabled optional definition must not break the player's action.
        }
    }

}
