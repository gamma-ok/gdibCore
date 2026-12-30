package me.gdib.core.modules.koth.service;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.koth.model.KothDefinition;

/** Editable reward inventory and protected read-only loot preview. */
public final class KothRewardMenuManager implements Listener {
	private final ModuleContext context;
	private final Map<UUID, MenuHolder> open = new HashMap<>();

	public KothRewardMenuManager(ModuleContext context) {
		this.context = context;
	}

	public void open(Player player, KothDefinition koth, boolean editable) {
		open(player, koth, editable, null);
	}

	public void open(Player player, KothDefinition koth, boolean editable, Runnable closeCallback) {
		FileConfiguration c = context.getModuleConfig().getConfig();
		String path = editable ? "menus.rewards" : "menus.loot";
		int rows = Math.max(1, Math.min(6, c.getInt(path + ".rows", 6)));
		String title = c.getString(path + ".title", editable ? "&8KoTH Rewards: <koth>" : "&8KoTH Loot: <koth>")
				.replace("<koth>", koth.getName());
		String formatted = ChatColor.translateAlternateColorCodes('&', title);
		MenuHolder holder = new MenuHolder(koth, editable, closeCallback);
		Inventory inv = Bukkit.createInventory(holder, rows * 9, formatted);
		holder.inventory = inv;
		List<?> items = koth.getYaml().getList("rewards.items", Collections.emptyList());
		for (Object item : items)
			if (item instanceof ItemStack) {
				if (inv.firstEmpty() != -1)
					inv.addItem(((ItemStack) item).clone());
				else
					holder.overflow.add(((ItemStack) item).clone());
			}
		open.put(player.getUniqueId(), holder);
		player.openInventory(inv);
	}

	@EventHandler
	public void onClick(InventoryClickEvent e) {
		if (!(e.getInventory().getHolder() instanceof MenuHolder))
			return;
		MenuHolder h = (MenuHolder) e.getInventory().getHolder();
		if (!h.editable)
			e.setCancelled(true);
	}

	@EventHandler
	public void onDrag(InventoryDragEvent e) {
		if (e.getInventory().getHolder() instanceof MenuHolder && !((MenuHolder) e.getInventory().getHolder()).editable)
			e.setCancelled(true);
	}

	@EventHandler
	public void onClose(InventoryCloseEvent e) {
		if (!(e.getInventory().getHolder() instanceof MenuHolder))
			return;
		MenuHolder h = (MenuHolder) e.getInventory().getHolder();
		if (h.closed)
			return;
		h.closed = true;
		if (open.get(e.getPlayer().getUniqueId()) == h)
			open.remove(e.getPlayer().getUniqueId());

		// Persist exactly once for this inventory close.
		save(h);

		if (h.editable && !h.suppressMessage) {
			me.gdib.core.common.message.MessageManager messages = context
					.getService(me.gdib.core.common.message.MessageManager.class);
			e.getPlayer().sendMessage(
					messages.get("koth.rewards.saved", Collections.singletonMap("koth", h.koth.getName())));
		}

		// Opening another inventory inside InventoryCloseEvent can recursively trigger
		// InventoryCloseEvent on Bukkit 1.8. Defer navigation until the next tick.
		if (!h.suppressMessage && h.closeCallback != null) {
			Player player = (Player) e.getPlayer();
			Bukkit.getScheduler().runTask(context.getPlugin(), () -> {
				if (player.isOnline())
					h.closeCallback.run();
			});
		}
	}

	private void save(MenuHolder h) {
		if (!h.editable || h.inventory == null)
			return;
		List<ItemStack> items = new ArrayList<>();
		for (ItemStack item : h.inventory.getContents())
			if (item != null && item.getType() != org.bukkit.Material.AIR)
				items.add(item.clone());
		for (ItemStack item : h.overflow)
			items.add(item.clone());
		h.koth.getYaml().set("rewards.items", items);
		h.koth.save();
	}

	public void closeFor(KothDefinition koth) {
		for (Map.Entry<UUID, MenuHolder> entry : new ArrayList<>(open.entrySet()))
			if (entry.getValue().koth.getId() == koth.getId()) {
				entry.getValue().suppressMessage = true;
				Player player = Bukkit.getPlayer(entry.getKey());
				if (player != null)
					player.closeInventory();
				else
					save(entry.getValue());
				open.remove(entry.getKey());
			}
	}

	public void shutdown() {
		for (Map.Entry<UUID, MenuHolder> entry : new ArrayList<>(open.entrySet())) {
			entry.getValue().suppressMessage = true;
			Player player = Bukkit.getPlayer(entry.getKey());
			if (player != null)
				player.closeInventory();
			else
				save(entry.getValue());
		}
		open.clear();
	}

	private static final class MenuHolder implements InventoryHolder {
		private final KothDefinition koth;
		private final boolean editable;
		private final Runnable closeCallback;
		private Inventory inventory;
		private boolean suppressMessage;
		private boolean closed;
		private final List<ItemStack> overflow = new ArrayList<>();

		private MenuHolder(KothDefinition k, boolean e, Runnable closeCallback) {
			koth = k;
			editable = e;
			this.closeCallback = closeCallback;
		}

		public Inventory getInventory() {
			return inventory;
		}
	}
}
