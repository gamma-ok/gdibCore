package me.gdib.core.modules.staffmode.listener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.staffmode.service.StaffChatBridge;
import me.gdib.core.modules.staffmode.service.StaffSocialSpyService;
import me.gdib.core.modules.staffmode.service.StaffVanishService;
import me.gdib.core.modules.worlds.service.WorldsService;
import org.bukkit.configuration.file.FileConfiguration;

/** Owns the Staff Online inventory and its interactions. */
public final class StaffListGUI implements Listener {
    private final StaffModeService staff;
    private final StaffVanishService vanish;
    private final StaffSocialSpyService spy;
    private final StaffChatBridge staffChat;
    private final MessageManager messages;
    private final WorldsService worlds;
    private final CombatService combat;
    private final FileConfiguration config;

    public StaffListGUI(StaffModeService staff, StaffVanishService vanish, StaffSocialSpyService spy,
            StaffChatBridge staffChat, MessageManager messages,
            WorldsService worlds, CombatService combat, FileConfiguration config) {
        this.staff = staff;
        this.vanish = vanish;
        this.spy = spy;
        this.staffChat = staffChat;
        this.messages = messages;
        this.worlds = worlds;
        this.combat = combat;
        this.config = config;
    }

    public void open(Player viewer) {
        int rows = Math.max(1, Math.min(6, config.getInt("staff-list.rows", 3)));
        String title = getTitle();
        Inventory inv = Bukkit.createInventory(null, rows * 9, title);
        int slot = 0;
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (target.hasPermission("gdib.staff") && slot < inv.getSize()) {
                ItemStack head = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
                SkullMeta meta = (SkullMeta) head.getItemMeta();
                meta.setOwner(target.getName());
                List<String> lines = new ArrayList<String>();
                String rank = resolveRank(target);
                for (String raw : config.getStringList("staff-list.info.lore")) {
                    String line = raw.replace("%player%", target.getName()).replace("%luckperms_prefix%", rank)
                            .replace("<staffmode-status>", status(staff.isInStaffMode(target)))
                            .replace("<staffchat-status>", status(staffChat.isEnabled(target)))
                            .replace("<socialspy-status>", status(spy.isEnabled(target)))
                            .replace("<vanish-status>", status(vanish.isVanished(target)));
                    lines.add(ChatColor.translateAlternateColorCodes('&', line));
                }
                // Minecraft 1.8 displays the item name as the first tooltip line.
                if (!lines.isEmpty()) {
                    meta.setDisplayName(lines.get(0));
                    meta.setLore(lines.size() > 1
                            ? new ArrayList<String>(lines.subList(1, lines.size()))
                            : Collections.<String>emptyList());
                } else {
                    meta.setDisplayName(ChatColor.RESET.toString());
                    meta.setLore(Collections.<String>emptyList());
                }
                head.setItemMeta(meta);
                inv.setItem(slot++, head);
            }
        }
        if (config.getBoolean("staff-list.fill-empty-slots", false)) {
            ItemStack filler = new ItemStack(Material.STAINED_GLASS_PANE, 1, (short) 7);
            ItemMeta meta = filler.getItemMeta();
            meta.setDisplayName(" ");
            filler.setItemMeta(meta);
            for (int i = 0; i < inv.getSize(); i++) {
                if (inv.getItem(i) == null)
                    inv.setItem(i, filler);
            }
        }
        viewer.openInventory(inv);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player))
            return;
        if (!getTitle().equals(event.getView().getTitle()))
            return;
        event.setCancelled(true);
        Player viewer = (Player) event.getWhoClicked();
        if (!viewer.hasPermission("gdib.staffmode.teleport"))
            return;
        ItemStack item = event.getCurrentItem();
        if (item == null || !item.hasItemMeta())
            return;
        String name = null;
        if (item.getItemMeta() instanceof SkullMeta)
            name = ((SkullMeta) item.getItemMeta()).getOwner();
        if (name == null || name.trim().isEmpty())
            name = ChatColor.stripColor(item.getItemMeta().getDisplayName());
        Player target = Bukkit.getPlayerExact(name);
        if (target != null && (worlds == null || worlds.isWorldAllowed(target.getWorld()))
                && (combat == null || !combat.isInCombat(viewer)))
            viewer.teleport(target.getLocation());
    }

    private String getTitle() {
        return ChatColor.translateAlternateColorCodes('&', config.getString("staff-list.title", "&8Staff Online"));
    }

    private String status(boolean enabled) {
        return messages.get(enabled ? "status.enabled" : "status.disabled");
    }

    private String resolveRank(Player target) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI"))
            return target.getName();
        try {
            Class<?> api = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            Object value = api.getMethod("setPlaceholders", org.bukkit.OfflinePlayer.class, String.class)
                    .invoke(null, target, "%luckperms_prefix%");
            return value == null || value.toString().equals("%luckperms_prefix%")
                    ? target.getName() : value.toString();
        } catch (Exception ignored) {
            return target.getName();
        }
    }
}
