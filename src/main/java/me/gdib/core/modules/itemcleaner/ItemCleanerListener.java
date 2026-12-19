package me.gdib.core.modules.itemcleaner;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;

/** Resets the age of newly spawned drops immediately. */
public final class ItemCleanerListener implements Listener {

	private final ItemAgeController ageController;

	public ItemCleanerListener(ItemAgeController ageController) {
		if (ageController == null)
			throw new IllegalArgumentException("ItemAgeController is required");
		this.ageController = ageController;
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onItemSpawn(ItemSpawnEvent event) {
		if (event.getEntity() != null) {
			ageController.resetAge(event.getEntity());
		}
	}
}
