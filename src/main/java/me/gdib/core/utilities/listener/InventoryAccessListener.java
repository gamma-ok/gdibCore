package me.gdib.core.utilities.listener;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.utilities.command.UtilityCommand;

/** Manages remote inventory views and read-only remote ender chests. */
public final class InventoryAccessListener implements Listener {
    private static final int GUI_SIZE = 45;
    private static final int DATA_SLOTS = 40;
    private static final Map<UUID, Access> ACCESS = new ConcurrentHashMap<>();
    private static final Map<UUID, InspectView> INSPECT = new ConcurrentHashMap<>();
    private static JavaPlugin plugin;
    private static int syncTask = -1;

    public InventoryAccessListener(JavaPlugin owner) {
        plugin = owner;
        if (syncTask != -1) Bukkit.getScheduler().cancelTask(syncTask);
        syncTask = Bukkit.getScheduler().scheduleSyncRepeatingTask(owner, InventoryAccessListener::syncViews, 2L, 2L);
    }

    /** Kept for compatibility with existing command call sites. */
    public static void watch(Player viewer, Inventory inventory, boolean editable) {
        if (viewer != null && inventory != null) ACCESS.put(viewer.getUniqueId(), new Access(editable));
    }

    public static void openInspect(Player viewer, Player target, boolean editable, String title) {
        if (viewer == null || target == null || !viewer.isOnline() || !target.isOnline()) return;
        if (viewer.getUniqueId().equals(target.getUniqueId())) return;
        InspectView previous = INSPECT.remove(viewer.getUniqueId());
        if (previous != null) commit(previous);
        InspectHolder holder = new InspectHolder(viewer.getUniqueId(), target.getUniqueId(), editable);
        holder.inventory = Bukkit.createInventory(holder, GUI_SIZE, title);
        ItemStack filler = new ItemStack(Material.STAINED_GLASS_PANE, 1, (short) 14);
        ItemMeta meta = filler.getItemMeta();
        meta.setDisplayName(" ");
        filler.setItemMeta(meta);
        for (int slot = DATA_SLOTS; slot < GUI_SIZE; slot++) holder.inventory.setItem(slot, filler.clone());
        InspectView view = new InspectView(holder);
        INSPECT.put(viewer.getUniqueId(), view);
        refresh(view, target);
        viewer.openInventory(holder.inventory);
    }

    public static void openInspect(Player viewer, Player target, boolean editable) {
        openInspect(viewer, target, editable, "Inspect: " + target.getName());
    }

    public static void clear() {
        ACCESS.clear();
        INSPECT.clear();
        if (plugin != null && syncTask != -1) Bukkit.getScheduler().cancelTask(syncTask);
        syncTask = -1;
        plugin = null;
    }

    private static void syncViews() {
        for (InspectView view : INSPECT.values()) {
            Player viewer = Bukkit.getPlayer(view.holder.viewer);
            Player target = Bukkit.getPlayer(view.holder.target);
            if (viewer == null || !viewer.isOnline()) { INSPECT.remove(view.holder.viewer, view); continue; }
            if (!isViewing(viewer, view)) { INSPECT.remove(view.holder.viewer, view); continue; }
            if (target == null || !target.isOnline()) { viewer.closeInventory(); continue; }
            if (!view.dirty) refresh(view, target);
        }
    }

    private static boolean isViewing(Player viewer, InspectView view) {
        Inventory top = viewer.getOpenInventory().getTopInventory();
        return top != null && top.getHolder() == view.holder
                && view.holder.viewer.equals(viewer.getUniqueId());
    }

    /** Target -> GUI. Only changed slots are touched. */
    private static void refresh(InspectView view, Player target) {
        ItemStack[] current = readTarget(target);
        for (int i = 0; i < DATA_SLOTS; i++) {
            if (!same(current[i], view.shown[i])) view.holder.inventory.setItem(i, clone(current[i]));
            view.shown[i] = clone(current[i]);
        }
    }

    /** Applies only viewer-modified slots, and only if the target has not changed that slot meanwhile. */
    private static void commit(InspectView view) {
        view.dirty = false;
        Player target = Bukkit.getPlayer(view.holder.target);
        if (target == null || !target.isOnline() || !view.holder.editable) return;
        boolean changed = false;
        for (int i = 0; i < DATA_SLOTS; i++) {
            ItemStack guiItem = view.holder.inventory.getItem(i);
            if (!same(guiItem, view.shown[i])) {
                // Never persist a mismatched item into one of the four armor positions.
                if (i >= 36 && i <= 39 && !isEmpty(guiItem) && !isValidArmorForSlot(guiItem, i))
                    continue;
                ItemStack targetNow = readTargetSlot(target, i);
                // If the target changed this slot after the last refresh, preserve the target's newer value.
                if (same(targetNow, view.shown[i])) {
                    writeTargetSlot(target, i, guiItem);
                    changed = true;
                }
            }
        }
        if (changed) target.updateInventory();
        refresh(view, target);
    }

    private static void scheduleCommit(InspectView view) {
        view.dirty = true;
        if (view.commitScheduled || plugin == null) return;
        view.commitScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            view.commitScheduled = false;
            if (INSPECT.get(view.holder.viewer) != view) return;
            commit(view);
        });
    }

    private static ItemStack[] readTarget(Player target) {
        PlayerInventory inv = target.getInventory();
        ItemStack[] out = new ItemStack[DATA_SLOTS];
        for (int i = 0; i < 27; i++) out[i] = clone(inv.getItem(i + 9));
        for (int i = 0; i < 9; i++) out[27 + i] = clone(inv.getItem(i));
        ItemStack[] armor = inv.getArmorContents(); // boots, leggings, chestplate, helmet
        for (int i = 0; i < 4; i++) out[36 + i] = clone(armor[3 - i]); // GUI: helmet -> boots
        return out;
    }

    private static ItemStack readTargetSlot(Player target, int slot) {
        if (slot < 0 || slot >= DATA_SLOTS) return null;
        return readTarget(target)[slot];
    }

    private static void writeTargetSlot(Player target, int slot, ItemStack item) {
        PlayerInventory inv = target.getInventory();
        ItemStack value = clone(item);
        if (slot < 27) inv.setItem(slot + 9, value);
        else if (slot < 36) inv.setItem(slot - 27, value);
        else {
            ItemStack[] armor = inv.getArmorContents();
            armor[3 - (slot - 36)] = value;
            inv.setArmorContents(armor);
        }
    }

    private static boolean isEmpty(ItemStack item) { return item == null || item.getType() == Material.AIR; }
    private static ItemStack clone(ItemStack item) { return isEmpty(item) ? null : item.clone(); }
    private static boolean same(ItemStack a, ItemStack b) {
        if (isEmpty(a) || isEmpty(b)) return isEmpty(a) && isEmpty(b);
        return a.equals(b);
    }

    /**
     * Armor positions in the editable inspect GUI are not generic storage slots.
     * Reject invalid placements before Bukkit applies the inventory transaction.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectArmorSlots(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player viewer = (Player) event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (!(holder instanceof InspectHolder)) return;

        InspectView view = INSPECT.get(viewer.getUniqueId());
        if (view == null || view.holder != holder || !view.holder.editable) return;

        int rawSlot = event.getRawSlot();

        // Shift-clicking armor from the player's inventory can be routed by Bukkit
        // into any available top slot. Require manual placement in the correct slot.
        if (rawSlot >= top.getSize() && event.isShiftClick()
                && isArmorItem(event.getCurrentItem())) {
            event.setCancelled(true);
            viewer.updateInventory();
            return;
        }

        if (rawSlot < 36 || rawSlot > 39) return;

        ItemStack incoming = null;
        InventoryAction action = event.getAction();

        if (action == InventoryAction.HOTBAR_SWAP || action == InventoryAction.HOTBAR_MOVE_AND_READD) {
            int hotbarButton = event.getHotbarButton();
            if (hotbarButton >= 0 && hotbarButton <= 8)
                incoming = viewer.getInventory().getItem(hotbarButton);
        } else if (action == InventoryAction.PLACE_ALL || action == InventoryAction.PLACE_ONE
                || action == InventoryAction.PLACE_SOME || action == InventoryAction.SWAP_WITH_CURSOR) {
            incoming = event.getCursor();
        }

        if (!isEmpty(incoming) && !isValidArmorForSlot(incoming, rawSlot)) {
            event.setCancelled(true);
            viewer.updateInventory();
        }
    }

    /** Prevents a drag transaction from placing one item type into incompatible armor slots. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectArmorDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player viewer = (Player) event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (!(holder instanceof InspectHolder)) return;

        InspectView view = INSPECT.get(viewer.getUniqueId());
        if (view == null || view.holder != holder || !view.holder.editable) return;

        ItemStack dragged = event.getOldCursor();
        if (isEmpty(dragged)) return;

        for (Integer rawSlot : event.getRawSlots()) {
            if (rawSlot >= 36 && rawSlot <= 39 && !isValidArmorForSlot(dragged, rawSlot)) {
                event.setCancelled(true);
                viewer.updateInventory();
                return;
            }
        }
    }

    private static boolean isValidArmorForSlot(ItemStack item, int guiSlot) {
        return !isEmpty(item) && expectedArmorGuiSlot(item.getType()) == guiSlot;
    }

    /** Returns the inspect GUI slot for a supported 1.8 armor item, or -1. */
    private static int expectedArmorGuiSlot(Material material) {
        if (material == null) return -1;
        String name = material.name();
        if (name.endsWith("_HELMET") || material == Material.PUMPKIN || material == Material.SKULL_ITEM)
            return 36;
        if (name.endsWith("_CHESTPLATE")) return 37;
        if (name.endsWith("_LEGGINGS")) return 38;
        if (name.endsWith("_BOOTS")) return 39;
        return -1;
    }

    private static boolean isArmorItem(ItemStack item) {
        return !isEmpty(item) && expectedArmorGuiSlot(item.getType()) >= 0;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player viewer = (Player) event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof InspectHolder) {
            InspectHolder inspectHolder = (InspectHolder) holder;
            InspectView view = INSPECT.get(viewer.getUniqueId());
            if (view == null || view.holder != inspectHolder) return;
            int raw = event.getRawSlot();
            boolean touchesData = raw >= 0 && raw < DATA_SLOTS;
            boolean shiftFromBottom = raw >= top.getSize() && event.isShiftClick();
            boolean doubleClick = event.getClick() == ClickType.DOUBLE_CLICK;
            if (inspectHolder.editable && (touchesData || shiftFromBottom || doubleClick)) scheduleCommit(view);
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectReadOnly(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player viewer = (Player) event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof InspectHolder) {
            InspectView view = INSPECT.get(viewer.getUniqueId());
            if (view != null && view.holder == holder) {
                int raw = event.getRawSlot();
                boolean fillerSlot = raw >= DATA_SLOTS && raw < top.getSize();
                boolean protectedReadOnly = !view.holder.editable &&
                        (raw < top.getSize() || event.isShiftClick() || event.getClick() == ClickType.DOUBLE_CLICK);
                if (fillerSlot || protectedReadOnly) {
                    event.setCancelled(true);
                    viewer.updateInventory();
                }
            }
            return;
        }
        Access access = ACCESS.get(viewer.getUniqueId());
        if (access != null && top.getType() == InventoryType.ENDER_CHEST && !access.editable) {
            if (event.getRawSlot() < top.getSize() || event.isShiftClick() || event.getClick() == ClickType.DOUBLE_CLICK) {
                event.setCancelled(true);
                viewer.updateInventory();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player viewer = (Player) event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof InspectHolder) {
            InspectView view = INSPECT.get(viewer.getUniqueId());
            if (view == null || view.holder != holder || !view.holder.editable) return;
            for (Integer raw : event.getRawSlots()) {
                if (raw < DATA_SLOTS) { scheduleCommit(view); break; }
            }
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player viewer = (Player) event.getWhoClicked();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof InspectHolder) {
            InspectView view = INSPECT.get(viewer.getUniqueId());
            if (view != null && view.holder == holder) {
                for (Integer raw : event.getRawSlots()) {
                    if (raw < top.getSize() && (!view.holder.editable || raw >= DATA_SLOTS)) {
                        event.setCancelled(true); viewer.updateInventory(); return;
                    }
                }
            }
            return;
        }
        Access access = ACCESS.get(viewer.getUniqueId());
        if (access != null && top.getType() == InventoryType.ENDER_CHEST && !access.editable) {
            for (Integer raw : event.getRawSlots()) if (raw < top.getSize()) { event.setCancelled(true); viewer.updateInventory(); return; }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player)) return;
        Player viewer = (Player) event.getPlayer();
        UUID id = viewer.getUniqueId();
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof InspectHolder) {
            InspectView view = INSPECT.get(id);
            if (view != null && view.holder == holder) {
                commit(view);
                INSPECT.remove(id, view);
            }
        }
        if (top.getType() == InventoryType.ENDER_CHEST) ACCESS.remove(id);
        if (UtilityCommand.isTrash(top)) top.clear();
    }

    private static final class Access {
        private final boolean editable;
        private Access(boolean editable) { this.editable = editable; }
    }

    private static final class InspectHolder implements InventoryHolder {
        private final UUID viewer, target;
        private final boolean editable;
        private Inventory inventory;
        private InspectHolder(UUID viewer, UUID target, boolean editable) {
            this.viewer = viewer; this.target = target; this.editable = editable;
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class InspectView {
        private final InspectHolder holder;
        private final ItemStack[] shown = new ItemStack[DATA_SLOTS];
        private boolean dirty;
        private boolean commitScheduled;
        private InspectView(InspectHolder holder) { this.holder = holder; }
    }
}
