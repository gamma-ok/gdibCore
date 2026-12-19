package me.gdib.core.utilities.listener;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.CoreContext;
import me.gdib.core.modules.statistics.service.StatsService;

/** Renders gdibCore's centralized PvP and environmental death announcements. */
public final class DeathMessageListener implements Listener {
    private final Plugin plugin;
    private final CoreContext context;
    private final MessageManager messages;

    public DeathMessageListener(Plugin plugin, CoreContext context, MessageManager messages) {
        if (plugin == null || context == null || messages == null)
            throw new IllegalArgumentException("Death message dependencies are required.");
        this.plugin = plugin;
        this.context = context;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        event.setDeathMessage(null);
        String causePath = killer != null && !killer.getUniqueId().equals(victim.getUniqueId())
                ? null : getCausePath(victim);
        // Statistics also records deaths at MONITOR priority. Defer rendering
        // until the next tick so the kill counters in the announcement include
        // the death that just occurred.
        plugin.getServer().getScheduler().runTask(plugin, () -> announce(victim, killer, causePath));
    }

    private void announce(Player victim, Player killer, String causePath) {
        if (victim == null)
            return;
        StatsService stats = context.getServiceRegistry().getOptional(StatsService.class).orElse(null);
        String message;
        if (killer != null && !killer.getUniqueId().equals(victim.getUniqueId())) {
            boolean hasItem = killer.getItemInHand() != null
                    && killer.getItemInHand().getType() != Material.AIR;
            String path = hasItem ? "death.killer-with-item" : "death.killer-without-item";
            Map<String, String> values = new LinkedHashMap<>();
            values.put("killer", killer.getName());
            values.put("player", victim.getName());
            values.put("killer-kills", stats == null ? "0" : stats.getPlaceholder(killer.getUniqueId(), "kills"));
            values.put("player-kills", stats == null ? "0" : stats.getPlaceholder(victim.getUniqueId(), "kills"));
            if (hasItem)
                values.put("item", getItemName(killer.getItemInHand()));

            message = messages.get(path);
            // The same PlaceholderAPI token appears twice, but each player can
            // have a different prefix. Resolve those prefixes against the
            // corresponding player before resolving the remaining victim tokens.
            String killerPrefix = resolvePlaceholder(killer, "%luckperms_prefix%");
            String victimPrefix = resolvePlaceholder(victim, "%luckperms_prefix%");
            int firstPrefix = message.indexOf("%luckperms_prefix%");
            if (firstPrefix >= 0) {
                message = message.substring(0, firstPrefix) + killerPrefix
                        + message.substring(firstPrefix + "%luckperms_prefix%".length());
                int secondPrefix = message.indexOf("%luckperms_prefix%", firstPrefix + killerPrefix.length());
                if (secondPrefix >= 0)
                    message = message.substring(0, secondPrefix) + victimPrefix
                            + message.substring(secondPrefix + "%luckperms_prefix%".length());
            }
            message = messages.format(message, values);
            message = resolvePlaceholder(victim, message);
        } else {
            String path = causePath == null ? "death.no-killer" : causePath;
            message = messages.get(path, Collections.singletonMap("player", victim.getName()));
            message = resolvePlaceholder(victim, message);
        }

        messages.broadcast(message);
    }

    private String getCausePath(Player player) {
        EntityDamageEvent lastDamage = player.getLastDamageCause();
        if (lastDamage == null)
            return "death.no-killer";
        switch (lastDamage.getCause()) {
        case FALL:
            return "death.causes.fall";
        case LAVA:
            return "death.causes.lava";
        case FIRE:
        case FIRE_TICK:
            return "death.causes.fire";
        case VOID:
            return "death.causes.void";
        case BLOCK_EXPLOSION:
        case ENTITY_EXPLOSION:
            return "death.causes.explosion";
        case DROWNING:
            return "death.causes.drowning";
        case SUFFOCATION:
            return "death.causes.suffocation";
        default:
            return "death.causes.other";
        }
    }

    private String getItemName(ItemStack item) {
        if (item == null || item.getType() == Material.AIR)
            return "their hand";
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName())
            return item.getItemMeta().getDisplayName();
        String name = item.getType().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        StringBuilder result = new StringBuilder();
        for (String word : name.split(" ")) {
            if (result.length() > 0)
                result.append(' ');
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    private String resolvePlaceholder(Player player, String input) {
        if (plugin.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                return me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, input);
            } catch (LinkageError | RuntimeException ignored) {
                // Optional integration: leave unresolved tokens visible if the
                // external placeholder provider is unavailable at runtime.
            }
        }
        return input;
    }
}
