package me.gdib.core.modules.itemcleaner;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.bukkit.entity.Item;

/**
 * Controls the actual EntityItem age used by Spigot 1.8.8 for natural despawn.
 * Bukkit's generic ticks-lived counter is separate from EntityItem's despawn
 * age in this server version, so both counters are kept low.
 */
public final class ItemAgeController {

	private final Method getHandle;
	private final Field itemAge;

	public ItemAgeController() {
		try {
			Class<?> craftItemClass = Class.forName("org.bukkit.craftbukkit.v1_8_R3.entity.CraftItem");
			Class<?> nmsItemClass = Class.forName("net.minecraft.server.v1_8_R3.EntityItem");

			getHandle = craftItemClass.getMethod("getHandle");
			itemAge = nmsItemClass.getDeclaredField("age");
			itemAge.setAccessible(true);
		} catch (ReflectiveOperationException | SecurityException exception) {
			throw new IllegalStateException("Could not initialize the Spigot 1.8.8 dropped-item age controller.",
					exception);
		}
	}

	public void resetAge(Item item) {
		if (item == null)
			return;
		try {
			Object handle = getHandle.invoke(item);
			itemAge.setInt(handle, 0);
			// Bukkit requires ticks-lived to be at least one. EntityItem's
			// separate age field above is the value used by Spigot despawning.
			item.setTicksLived(1);
		} catch (ReflectiveOperationException | IllegalArgumentException exception) {
			throw new IllegalStateException("Could not reset the natural despawn age of a dropped item.", exception);
		}
	}
}
