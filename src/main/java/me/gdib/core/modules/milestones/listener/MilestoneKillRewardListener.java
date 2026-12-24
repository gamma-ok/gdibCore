package me.gdib.core.modules.milestones.listener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import me.gdib.core.common.inventory.CustomStackInventory;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.economy.EconomyResult;
import me.gdib.core.economy.EconomyService;

/** Configured PvP kill rewards with a persistent attacker/victim anti-farming cooldown. */
public final class MilestoneKillRewardListener implements Listener {
    private static final String COOLDOWN_PREFIX = "milestones:kill-cooldown:";
    private final JavaPlugin plugin;
    private final FileConfiguration config;
    private final EconomyService economy;
    private final StorageManager storage;
    private final MessageManager messages;
    private final Set<String> processing = ConcurrentHashMap.newKeySet();

    public MilestoneKillRewardListener(JavaPlugin plugin, FileConfiguration config, EconomyService economy,
            StorageManager storage, MessageManager messages) {
        this.plugin = plugin; this.config = config; this.economy = economy;
        this.storage = storage; this.messages = messages;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (!config.getBoolean("enabled", true)) return;
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) return;

        String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
        if (!processing.add(pair)) return;

        long now = System.currentTimeMillis();
        boolean antiFarming = config.getBoolean("anti-farming.enabled", true);
        long cooldownMillis = Math.max(0L, config.getLong("anti-farming.cooldown", 300L)) * 1000L;
        String key = COOLDOWN_PREFIX + pair;

        storage.load(key).whenComplete((stored, loadError) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (loadError != null) {
                plugin.getLogger().warning("[Milestones] Could not read kill reward cooldown: " + loadError.getMessage());
                processing.remove(pair);
                return;
            }

            long previous = 0L;
            if (stored != null && stored.isPresent()) {
                try { previous = Long.parseLong(stored.get()); }
                catch (NumberFormatException ignored) { }
            }
            if (antiFarming && cooldownMillis > 0L && previous > 0L && now - previous < cooldownMillis) {
                if (killer.isOnline()) killer.sendMessage(messages.get("milestones.kill-rewards.anti-farming-blocked"));
                processing.remove(pair);
                return;
            }

            if (!antiFarming || cooldownMillis <= 0L) {
                try { deliver(killer, victim); }
                finally { processing.remove(pair); }
                return;
            }

            // Persist the cooldown before granting anything. If persistence fails, fail closed
            // rather than granting a reward that could be farmed again after a restart.
            storage.save(key, String.valueOf(now)).whenComplete((ignored, saveError) ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        try {
                            if (saveError != null) {
                                plugin.getLogger().warning("[Milestones] Could not persist kill reward cooldown; reward was withheld: "
                                        + saveError.getMessage());
                                return;
                            }
                            deliver(killer, victim);
                        } finally {
                            processing.remove(pair);
                        }
                    }));
        }));
    }

    private void deliver(Player killer, Player victim) {
        if (!killer.isOnline()) return;
        ConfigurationSection selected = config.getConfigurationSection("default");
        ConfigurationSection custom = config.getConfigurationSection("custom");
        if (custom != null) for (String profile : custom.getKeys(false)) {
            ConfigurationSection candidate = custom.getConfigurationSection(profile);
            if (candidate != null && killer.hasPermission(candidate.getString("permission", ""))) selected = candidate;
        }
        if (selected == null) return;
        double money = selected.getDouble("money", 0.0D);
        if (money > 0.0D) {
            EconomyResult result;
            if (economy == null || !economy.isAvailable()) result = null;
            else if (economy instanceof me.gdib.core.economy.EconomyManager)
                result = ((me.gdib.core.economy.EconomyManager) economy).depositSilently(killer.getUniqueId(), money);
            else result = economy.deposit(killer.getUniqueId(), money);
            if (result == null || !result.isSuccess()) {
                plugin.getLogger().warning("[Milestones] Kill reward money could not be deposited for " + killer.getName());
            } else {
                Map<String, String> values = new HashMap<>();
                values.put("money", economy instanceof me.gdib.core.economy.EconomyManager
                        ? ((me.gdib.core.economy.EconomyManager) economy).format(money) : String.valueOf(money));
                values.put("victim", victim.getName());
                killer.sendMessage(messages.get("milestones.kill-rewards.money", values));
            }
        }
        if (selected.getBoolean("drop-head", false)) {
            ItemStack head = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
            ItemMeta meta = head.getItemMeta();
            if (meta instanceof SkullMeta) { ((SkullMeta) meta).setOwner(victim.getName()); head.setItemMeta(meta); }
            // Kill reward heads are world drops by design, never inventory deliveries.
            killer.getWorld().dropItemNaturally(victim.getLocation(), head);
        }
        int index = 0;
        for (Map<?, ?> raw : selected.getMapList("items")) {
            ItemStack item = createItem(raw, killer.getName());
            if (item != null) CustomStackInventory.add(killer.getInventory(), item).forEach(left -> killer.getWorld().dropItemNaturally(killer.getLocation(), left));
            else plugin.getLogger().warning("[Milestones] Invalid kill reward item at index " + index);
            index++;
        }
        for (String template : selected.getStringList("commands")) {
            String command = replace(template, killer.getName(), victim.getName());
            if (command.startsWith("/")) command = command.substring(1);
            if (!command.trim().isEmpty() && !Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command))
                plugin.getLogger().warning("[Milestones] Kill reward command returned false: " + command);
        }
    }

    private ItemStack createItem(Map<?, ?> raw, String player) {
        Object value = raw.get("material");
        Material material = value instanceof Number ? Material.getMaterial(((Number) value).intValue())
                : value == null ? null : Material.matchMaterial(String.valueOf(value));
        if (material == null || material == Material.AIR) return null;
        int amount = raw.get("amount") instanceof Number ? ((Number) raw.get("amount")).intValue() : 1;
        if (amount < 1 || amount > CustomStackInventory.MAX_ITEM_AMOUNT) return null;
        int data = raw.get("data") instanceof Number ? ((Number) raw.get("data")).intValue() : 0;
        ItemStack item = new ItemStack(material, amount, (short) data);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (raw.get("name") != null) meta.setDisplayName(color(String.valueOf(raw.get("name")).replace("%player_name%", player)));
            if (raw.get("lore") instanceof List<?>) {
                List<String> lore = new ArrayList<>();
                for (Object line : (List<?>) raw.get("lore")) lore.add(color(String.valueOf(line).replace("%player_name%", player)));
                meta.setLore(lore);
            }
            item.setItemMeta(meta);
        }
        if (raw.get("enchantments") instanceof Map<?, ?>) for (Map.Entry<?, ?> enchant : ((Map<?, ?>) raw.get("enchantments")).entrySet()) {
            Enchantment type = Enchantment.getByName(String.valueOf(enchant.getKey()).toUpperCase(java.util.Locale.ROOT));
            if (type != null) item.addUnsafeEnchantment(type, enchant.getValue() instanceof Number ? ((Number) enchant.getValue()).intValue() : 1);
        }
        return item;
    }

    private String replace(String text, String player, String victim) {
        return text.replace("<player>", player).replace("<victim>", victim).replace("<clan>", "").replace("<milestone>", "");
    }
    private String color(String value) { return value.replace('&', '\u00a7'); }
}
