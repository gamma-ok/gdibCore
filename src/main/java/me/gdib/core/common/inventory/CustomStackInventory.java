package me.gdib.core.common.inventory;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Inserts configured reward items while allowing custom stacks above a material's
 * vanilla maximum. Minecraft 1.8.8 safely represents item counts up to 127.
 */
public final class CustomStackInventory {
    public static final int MAX_STACK_SIZE = 127;
    public static final int STORAGE_SLOTS = 36;
    public static final int MAX_ITEM_AMOUNT = MAX_STACK_SIZE * STORAGE_SLOTS;

    private CustomStackInventory() { }

    /** Inserts the item into storage slots and returns any amount that did not fit. */
    public static List<ItemStack> add(Inventory inventory, ItemStack source) {
        List<ItemStack> leftovers = new ArrayList<>();
        if (inventory == null || source == null || source.getType() == org.bukkit.Material.AIR) {
            if (source != null) leftovers.add(source.clone());
            return leftovers;
        }

        int remaining = source.getAmount();
        int slots = Math.min(STORAGE_SLOTS, inventory.getSize());
        int vanillaMaximum = Math.max(1, source.getType().getMaxStackSize());

        // Only vanilla-sized rewards may merge, and only up to the material's normal limit.
        // Oversized custom rewards are kept isolated in their own slot(s).
        if (remaining <= vanillaMaximum) {
            for (int slot = 0; slot < slots && remaining > 0; slot++) {
                ItemStack current = inventory.getItem(slot);
                if (current == null || current.getType() == org.bukkit.Material.AIR
                        || !current.isSimilar(source)) continue;
                // Never normalize or extend an already oversized custom stack by merging into it.
                if (current.getAmount() > vanillaMaximum) continue;
                int capacity = vanillaMaximum - current.getAmount();
                if (capacity <= 0) continue;
                int moved = Math.min(capacity, remaining);
                ItemStack updated = current.clone();
                updated.setAmount(current.getAmount() + moved);
                inventory.setItem(slot, updated);
                remaining -= moved;
            }
        }

        // Place any remainder into empty slots. Custom-sized rewards remain isolated;
        // ordinary rewards naturally remain at or below the material's vanilla maximum.
        for (int slot = 0; slot < slots && remaining > 0; slot++) {
            ItemStack current = inventory.getItem(slot);
            if (current != null && current.getType() != org.bukkit.Material.AIR) continue;
            int moved = Math.min(MAX_STACK_SIZE, remaining);
            ItemStack stack = source.clone();
            stack.setAmount(moved);
            inventory.setItem(slot, stack);
            remaining -= moved;
        }

        // Keep leftovers in valid custom-stack chunks for the caller to drop or reject.
        while (remaining > 0) {
            int moved = Math.min(MAX_STACK_SIZE, remaining);
            ItemStack leftover = source.clone();
            leftover.setAmount(moved);
            leftovers.add(leftover);
            remaining -= moved;
        }
        return leftovers;
    }
}
