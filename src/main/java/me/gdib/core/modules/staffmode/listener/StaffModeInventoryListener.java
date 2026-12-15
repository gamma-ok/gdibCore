package me.gdib.core.modules.staffmode.listener;

import java.util.Set;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.configuration.file.FileConfiguration;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.staffmode.service.StaffFreezeService;
import me.gdib.core.modules.staffmode.service.StaffInspectManager;
import me.gdib.core.modules.staffmode.service.StaffItemManager;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.staffmode.service.StaffVanishService;

/** Protects StaffMode tools and inventory slots from unauthorized manipulation. */
public final class StaffModeInventoryListener implements Listener {
    private final ModuleContext context;
    private final StaffInspectManager inspectManager;
    private final StaffModeService staff;
    private final StaffItemManager items;
    private final StaffVanishService vanish;
    private final StaffFreezeService freeze;
    private final FileConfiguration config;

    public StaffModeInventoryListener(ModuleContext context, StaffInspectManager inspectManager,
            StaffModeService staff, StaffItemManager items, StaffVanishService vanish,
            StaffFreezeService freeze, FileConfiguration config) {
        this.context = context;
        this.inspectManager = inspectManager;
        this.staff = staff;
        this.items = items;
        this.vanish = vanish;
        this.freeze = freeze;
        this.config = config;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player))
            return;

        Player player = (Player) event.getWhoClicked();
        if (inspectManager.isInspectInventory(player) || isStaffListView(event.getView().getTitle()))
            return;

        if (freeze.isFrozen(player)) {
            event.setCancelled(true);
            resyncInventory(player);
            return;
        }
        if (!staff.isInStaffMode(player))
            return;

        if (touchesProtectedHotbar(event) || items.isStaffItem(event.getCurrentItem())
                || items.isStaffItem(event.getCursor())) {
            cancelProtectedInteraction(player, event);
            return;
        }

        boolean bottom = event.getClickedInventory() != null
                && event.getClickedInventory().equals(event.getView().getBottomInventory());
        if (!bottom && event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            event.setCancelled(true);
            resyncInventory(player);
            return;
        }
        if (!player.hasPermission("gdib.staffmode.creative")) {
            event.setCancelled(true);
            resyncInventory(player);
            return;
        }
        if (event.getClick() == ClickType.DOUBLE_CLICK) {
            for (ItemStack content : player.getInventory().getContents()) {
                if (items.isStaffItem(content)) {
                    event.setCancelled(true);
                    resyncInventory(player);
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player))
            return;

        Player player = (Player) event.getWhoClicked();
        if (inspectManager.isInspectInventory(player)) {
            ItemStack cursorBefore = cloneItem(event.getOldCursor());
            event.setCancelled(true);
            inspectManager.resyncInspectCursor(player, cursorBefore);
            return;
        }
        if (isStaffListView(event.getView().getTitle()) || freeze.isFrozen(player)) {
            event.setCancelled(true);
            resyncInventory(player);
            return;
        }
        if (!staff.isInStaffMode(player))
            return;

        ItemStack dragCursor = cloneItem(event.getOldCursor());
        if (items.isStaffItem(dragCursor))
            dragCursor = null;
        if (items.isStaffItem(event.getOldCursor())) {
            event.setCancelled(true);
            restoreProtectedStaffItems(player, dragCursor);
            return;
        }

        int topSize = event.getView().getTopInventory().getSize();
        Set<Integer> protectedSlots = items.getProtectedSlots();
        for (int rawSlot : event.getRawSlots()) {
            if (event.getView().getType() == InventoryType.CREATIVE && rawSlot >= 36 && rawSlot <= 44
                    && protectedSlots.contains(rawSlot - 36)) {
                event.setCancelled(true);
                restoreProtectedStaffItems(player, dragCursor);
                return;
            }
            if (rawSlot >= topSize) {
                int hotbarSlot = rawSlot - topSize;
                if (hotbarSlot >= 0 && hotbarSlot <= 8 && protectedSlots.contains(hotbarSlot)) {
                    event.setCancelled(true);
                    restoreProtectedStaffItems(player, dragCursor);
                    return;
                }
            }
        }
        if (!player.hasPermission("gdib.staffmode.creative")) {
            event.setCancelled(true);
            resyncInventory(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (inspectManager.isInspectInventory(player)) {
            event.setCancelled(true);
            resyncInventory(player);
            return;
        }
        if (freeze.isFrozen(player)) {
            event.setCancelled(true);
            return;
        }
        if (staff.isInStaffMode(player)
                && (!player.hasPermission("gdib.staffmode.creative")
                        || items.isStaffItem(event.getItemDrop().getItemStack()))) {
            event.setCancelled(true);
            if (items.isStaffItem(event.getItemDrop().getItemStack()))
                restoreProtectedStaffItems(player, null);
            else
                resyncInventory(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onCreative(InventoryCreativeEvent event) {
        if (!(event.getWhoClicked() instanceof Player))
            return;

        Player player = (Player) event.getWhoClicked();
        if (inspectManager.isInspectInventory(player)) {
            ItemStack cursorBefore = cloneItem(event.getCursor());
            event.setCancelled(true);
            inspectManager.resyncInspectCursor(player, cursorBefore);
            return;
        }
        if (!staff.isInStaffMode(player))
            return;

        boolean protectedSlot = touchesProtectedHotbar(event);
        boolean staffToolOnEvent = items.isStaffItem(event.getCurrentItem())
                || items.isStaffItem(event.getCursor()) || items.isStaffItem(player.getItemOnCursor());
        if (protectedSlot || staffToolOnEvent || !player.hasPermission("gdib.staffmode.creative"))
            cancelProtectedInteraction(player, event);
    }

    private boolean isStaffListView(String title) {
        String configured = config.getString("staff-list.title", "&8Staff Online");
        return title.equals(ChatColor.translateAlternateColorCodes('&', configured));
    }

    private boolean touchesProtectedHotbar(InventoryClickEvent event) {
        Set<Integer> protectedSlots = items.getProtectedSlots();
        if (protectedSlots.isEmpty())
            return false;

        int hotbarButton = event.getHotbarButton();
        if ((event.getClick() == ClickType.NUMBER_KEY || event.getAction() == InventoryAction.HOTBAR_SWAP
                || event.getAction() == InventoryAction.HOTBAR_MOVE_AND_READD) && hotbarButton >= 0
                && protectedSlots.contains(hotbarButton))
            return true;

        Inventory clicked = event.getClickedInventory();
        int slot = event.getSlot();
        int rawSlot = event.getRawSlot();
        if ((clicked instanceof PlayerInventory || event.getSlotType() == InventoryType.SlotType.QUICKBAR)
                && slot >= 0 && slot <= 8 && protectedSlots.contains(slot))
            return true;

        // Creative inventory exposes the hotbar as raw/local slots 36..44 in 1.8.
        // Forks differ in InventoryView#getType() and getSlot(), so use all signals.
        boolean playerInventorySlot = clicked instanceof PlayerInventory
                || event.getSlotType() == InventoryType.SlotType.QUICKBAR
                || event.getView().getType() == InventoryType.CREATIVE;
        if (playerInventorySlot) {
            if (rawSlot >= 36 && rawSlot <= 44 && protectedSlots.contains(rawSlot - 36))
                return true;
            if (slot >= 36 && slot <= 44 && protectedSlots.contains(slot - 36))
                return true;
            if (slot >= 0 && slot <= 8 && protectedSlots.contains(slot))
                return true;
        }
        return false;
    }

    private void cancelProtectedInteraction(Player player, InventoryClickEvent event) {
        ItemStack cursorBefore = cloneItem(event.getCursor());
        if (items.isStaffItem(cursorBefore))
            cursorBefore = null;
        event.setCancelled(true);
        restoreProtectedStaffItems(player, cursorBefore, event.getView().getType() == InventoryType.CREATIVE);
    }

    private void resyncInventory(final Player player) {
        if (player == null || !player.isOnline())
            return;
        player.updateInventory();
        context.runSync(() -> {
            if (player.isOnline())
                player.updateInventory();
        });
    }

    private void restoreProtectedStaffItems(final Player player, final ItemStack cursorSnapshot) {
        restoreProtectedStaffItems(player, cursorSnapshot, false);
    }

    private void restoreProtectedStaffItems(final Player player, final ItemStack cursorSnapshot,
            final boolean closeCreativeInventory) {
        resyncInventory(player);
        context.runSync(() -> {
            if (!player.isOnline() || !staff.isInStaffMode(player))
                return;
            // In 1.8 creative mode the client can retain a predicted cursor stack
            // even after the server cancels the click. Closing the creative window
            // forces a full authoritative inventory resync for protected slots.
            if (closeCreativeInventory && player.getOpenInventory().getType() == InventoryType.CREATIVE)
                player.closeInventory();
            player.setItemOnCursor(cloneItem(cursorSnapshot));
            items.removeStaffItems(player);
            items.give(player, vanish.isVanished(player));
            player.updateInventory();
        });
    }

    private ItemStack cloneItem(ItemStack item) {
        return item == null ? null : item.clone();
    }
}
