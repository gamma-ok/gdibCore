package me.gdib.core.modules.itemcleaner;

import java.util.Collection;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.Location;

import me.gdib.core.common.message.MessageManager;

/**
 * Performs item-only cleanup in one world, all worlds, or a spherical radius.
 */
public final class ItemCleanerManager {

	private final MessageManager messages;
	private final ItemAgeController ageController;

	public ItemCleanerManager(MessageManager messages, ItemAgeController ageController) {
		if (messages == null || ageController == null)
			throw new IllegalArgumentException("MessageManager and ItemAgeController are required");
		this.messages = messages;
		this.ageController = ageController;
	}

	public int clearWorld(World world) {
		if (world == null)
			return 0;
		return removeItems(world.getEntities());
	}

	public int clearAllWorlds() {
		int removed = 0;
		for (World world : Bukkit.getWorlds()) {
			removed += clearWorld(world);
		}
		return removed;
	}

	public int clearRadius(Location center, double radius) {
		if (center == null || center.getWorld() == null || !Double.isFinite(radius) || radius <= 0.0D)
			return 0;

		double radiusSquared = radius * radius;
		int removed = 0;
		for (Entity entity : center.getWorld().getEntities()) {
			if (!(entity instanceof Item) || !entity.isValid())
				continue;
			if (entity.getLocation().distanceSquared(center) <= radiusSquared) {
				entity.remove();
				if (!entity.isValid())
					removed++;
			}
		}
		return removed;
	}

	public void preventNaturalDespawn() {
		for (World world : Bukkit.getWorlds()) {
			for (Entity entity : world.getEntities()) {
				if (entity instanceof Item && entity.isValid() && entity.getTicksLived() > 0) {
					ageController.resetAge((Item) entity);
				}
			}
		}
	}

	private int removeItems(Collection<Entity> entities) {
		int removed = 0;
		for (Entity entity : entities) {
			if (entity instanceof Item && entity.isValid()) {
				entity.remove();
				if (!entity.isValid())
					removed++;
			}
		}
		return removed;
	}

	public void sendResult(org.bukkit.command.CommandSender sender, int amount) {
		if (amount <= 0) {
			sender.sendMessage(messages.get("item-cleaner.no-items"));
			return;
		}
		sender.sendMessage(messages.get("item-cleaner.cleaned",
				java.util.Collections.singletonMap("amount", String.valueOf(amount))));
	}

	public void broadcastResult(int amount) {
		if (amount <= 0) {
			messages.broadcast(messages.get("item-cleaner.no-items"));
			return;
		}
		messages.broadcast(messages.get("item-cleaner.cleaned",
				java.util.Collections.singletonMap("amount", String.valueOf(amount))));
	}
}
