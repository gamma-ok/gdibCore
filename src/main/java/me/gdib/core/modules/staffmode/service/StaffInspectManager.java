package me.gdib.core.modules.staffmode.service;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.common.message.MessageManager;

/** Manages read-only player inventory inspections and their refresh lifecycle. */
public final class StaffInspectManager implements Listener {
    private final ModuleContext context;
    private final MessageManager messages;
    private final org.bukkit.configuration.file.FileConfiguration config;
    private final Map<UUID, InspectSession> inspectSessions = new HashMap<>();

    public StaffInspectManager(ModuleContext context, MessageManager messages,
            org.bukkit.configuration.file.FileConfiguration config) {
        this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");
        this.messages = Objects.requireNonNull(messages, "MessageManager cannot be null");
        this.config = Objects.requireNonNull(config, "FileConfiguration cannot be null");
    }

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onInventoryClick(InventoryClickEvent e) {
		if (!(e.getWhoClicked() instanceof Player))
			return;
		Player p = (Player) e.getWhoClicked();
		InspectSession inspect = inspectSessions.get(p.getUniqueId());
		if (inspect == null || !isInspectView(p, inspect))
			return;

		// Inspect and Ender Chest are read-only. Preserve the cursor and reject
		// every action except a plain left/right click on the Ender Chest icon.
		ItemStack cursorBefore = cloneItem(e.getCursor());
		e.setCancelled(true);
		resyncInspectCursor(p, cursorBefore);
		if (!p.hasPermission("gdib.command.inspect")
				|| (inspect.enderChest && !p.hasPermission("gdib.command.inspect.enderchest"))) {
			closeInspect(p.getUniqueId());
			p.closeInventory();
			messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
			return;
		}
		if (!inspect.enderChest && e.getRawSlot() == 44 && isNormalInspectActivation(e)) {
			Player target = Bukkit.getPlayer(inspect.targetId);
			if (!p.hasPermission("gdib.command.inspect.enderchest")) {
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
			} else if (target != null && target.isOnline()) {
				openEnderChest(p, target);
			}
		}
	}

	private boolean isNormalInspectActivation(InventoryClickEvent event) {
		ClickType click = event.getClick();
		return (click == ClickType.LEFT || click == ClickType.RIGHT) && (event.getAction() == InventoryAction.PICKUP_ALL
				|| event.getAction() == InventoryAction.PICKUP_HALF);
	}

	private ItemStack cloneItem(ItemStack item) {
		return item == null ? null : item.clone();
	}

	public void resyncInspectCursor(final Player player, final ItemStack cursorSnapshot) {
		if (player == null || !player.isOnline())
			return;
		context.runSync(new Runnable() {
			@Override
			public void run() {
				if (!player.isOnline())
					return;
				player.setItemOnCursor(cursorSnapshot == null ? null : cursorSnapshot.clone());
				player.updateInventory();
			}
		});
	}


	public void openInspect(Player viewer, Player target) {
		if (viewer == null || target == null || !viewer.isOnline() || !target.isOnline())
			return;
		closeInspect(viewer.getUniqueId());
		String title = color(
				config.getString("inspect.title", "&8Inspect: &e%player%").replace("%player%", target.getName()));
		InspectInventoryHolder holder = new InspectInventoryHolder(viewer.getUniqueId());
		Inventory inv = Bukkit.createInventory(holder, 45, title);
		holder.setInventory(inv);
		renderInspect(inv, target);
		viewer.openInventory(inv);
		startInspectSession(viewer, target, inv, false, holder);
	}

	private void openEnderChest(Player viewer, Player target) {
		if (!viewer.hasPermission("gdib.command.inspect")
				|| !viewer.hasPermission("gdib.command.inspect.enderchest")) {
			messages.send(viewer, "general.no-permission", Collections.<String, String>emptyMap());
			return;
		}
		if (target == null || !target.isOnline())
			return;
		closeInspect(viewer.getUniqueId());
		String title = color(config.getString("inspect.enderchest.title", "&8Ender Chest: &e%player%")
				.replace("%player%", target.getName()));
		InspectInventoryHolder holder = new InspectInventoryHolder(viewer.getUniqueId());
		Inventory inv = Bukkit.createInventory(holder, 27, title);
		holder.setInventory(inv);
		renderEnderChest(inv, target);
		viewer.openInventory(inv);
		startInspectSession(viewer, target, inv, true, holder);
	}

	private void startInspectSession(Player viewer, Player target, Inventory inventory, boolean enderChest,
			InspectInventoryHolder holder) {
		InspectSession session = new InspectSession(target.getUniqueId(), enderChest, holder);
		inspectSessions.put(viewer.getUniqueId(), session);
		session.taskId = context.runTimer(() -> {
			if (!viewer.isOnline() || !target.isOnline() || !isInspectView(viewer, session)) {
				closeInspect(viewer.getUniqueId());
				return;
			}
			boolean hasInspectPermission = viewer.hasPermission("gdib.command.inspect");
			boolean hasEnderChestPermission = viewer.hasPermission("gdib.command.inspect.enderchest");
			if (!hasInspectPermission || (session.enderChest && !hasEnderChestPermission)) {
				viewer.closeInventory();
				messages.send(viewer, "general.no-permission", Collections.<String, String>emptyMap());
				closeInspect(viewer.getUniqueId());
				return;
			}
			if (session.enderChest)
				renderEnderChest(inventory, target);
			else
				renderInspect(inventory, target);
		}, 10L, 10L);
	}

	public boolean isInspectInventory(Player viewer) {
		if (viewer == null)
			return false;
		InspectSession session = inspectSessions.get(viewer.getUniqueId());
		return session != null && isInspectView(viewer, session);
	}

	private boolean isInspectView(Player viewer, InspectSession session) {
		if (viewer == null || session == null || !viewer.isOnline())
			return false;
		Inventory top = viewer.getOpenInventory().getTopInventory();
		return top != null && top.getHolder() == session.holder
				&& session.holder.getViewerId().equals(viewer.getUniqueId());
	}

	private void closeInspect(UUID viewerId) {
		InspectSession session = inspectSessions.remove(viewerId);
		if (session != null && session.taskId >= 0)
			context.cancelTask(session.taskId);
	}

	public void shutdown() {
		for (InspectSession session : inspectSessions.values()) {
			if (session.taskId >= 0)
				context.cancelTask(session.taskId);
		}
		inspectSessions.clear();
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onInventoryClose(InventoryCloseEvent e) {
		if (!(e.getPlayer() instanceof Player))
			return;
		Player viewer = (Player) e.getPlayer();
		InspectSession session = inspectSessions.get(viewer.getUniqueId());
		if (session != null && e.getView().getTopInventory().getHolder() == session.holder) {
			closeInspect(viewer.getUniqueId());
		}
	}

	private void renderInspect(Inventory inv, Player target) {
		// GUI rows 0-26 show the player's main inventory (Bukkit slots 9-35).
		for (int guiSlot = 0; guiSlot < 27; guiSlot++) {
			ItemStack item = target.getInventory().getItem(guiSlot + 9);
			inv.setItem(guiSlot, item == null ? null : item.clone());
		}
		// GUI row 27-35 shows the player's hotbar (Bukkit slots 0-8).
		for (int guiSlot = 27; guiSlot < 36; guiSlot++) {
			ItemStack item = target.getInventory().getItem(guiSlot - 27);
			inv.setItem(guiSlot, item == null ? null : item.clone());
		}
		ItemStack[] armor = target.getInventory().getArmorContents();
		inv.setItem(36, cloneOrNull(armor[3])); // Helmet
		inv.setItem(37, cloneOrNull(armor[2])); // Chestplate
		inv.setItem(38, cloneOrNull(armor[1])); // Leggings
		inv.setItem(39, cloneOrNull(armor[0])); // Boots
		inv.setItem(40, buildInfoItem("health-hunger", Material.NETHER_STAR, "&cHealth & Hunger", target));
		inv.setItem(41, buildInfoItem("gamemode", Material.BOOK, "&aGamemode", target));
		inv.setItem(42, buildInfoItem("effects", Material.BREWING_STAND_ITEM, "&dActive Effects", target));
		inv.setItem(43, buildInfoItem("flight", Material.FEATHER, "&bFlight", target));
		inv.setItem(44, buildInfoItem("enderchest", Material.ENDER_CHEST, "&5Ender Chest", target));
	}

	private void renderEnderChest(Inventory inv, Player target) {
		ItemStack[] contents = target.getEnderChest().getContents();
		for (int slot = 0; slot < 27; slot++)
			inv.setItem(slot, cloneOrNull(contents[slot]));
	}

	private ItemStack buildInfoItem(String key, Material fallback, String defaultName, Player target) {
		String path = "inspect.items." + key;
		Material material = Material.getMaterial(config.getString(path + ".material", fallback.name()));
		if (material == null)
			material = fallback;
		ItemStack item = new ItemStack(material);
		ItemMeta meta = item.getItemMeta();
		meta.setDisplayName(color(config.getString(path + ".name", defaultName)));
		List<String> lore = new ArrayList<>();
		List<String> configured = config.getStringList(path + ".lore");
		if (configured.isEmpty())
			configured = Collections.singletonList("&7Information unavailable.");
		for (String raw : configured) {
			if (raw.contains("%effects%")) {
				List<String> effectLines = getEffectLines(target);
				for (String effect : effectLines)
					lore.add(color(raw.replace("%effects%", effect)));
				continue;
			}
			String line = raw.replace("%health%", Long.toString(Math.round(target.getHealth())))
					.replace("%max_health%", Long.toString(Math.round(target.getMaxHealth())))
					.replace("%hunger%", Integer.toString(target.getFoodLevel()))
					.replace("%gamemode%", target.getGameMode().name()).replace("%world%", target.getWorld().getName())
					.replace("%allow_flight%", target.getAllowFlight() ? "&aYes" : "&cNo")
					.replace("%flying%", target.isFlying() ? "&aYes" : "&cNo");
			lore.add(color(line));
		}
		meta.setLore(lore);
		item.setItemMeta(meta);
		return item;
	}

	private List<String> getEffectLines(Player target) {
		List<String> lines = new ArrayList<>();
		for (PotionEffect effect : target.getActivePotionEffects()) {
			lines.add("&f" + effect.getType().getName() + " " + (effect.getAmplifier() + 1) + " (&e"
					+ formatDuration(effect.getDuration()) + "&f)");
		}
		if (lines.isEmpty())
			lines.add("&7None");
		return lines;
	}

	private String formatDuration(int ticks) {
		int seconds = Math.max(0, ticks / 20);
		return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
	}

	private ItemStack cloneOrNull(ItemStack item) {
		return item == null ? null : item.clone();
	}

	private String color(String text) {
		return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
	}

	private static final class InspectSession {
		final UUID targetId;
		final boolean enderChest;
		final InspectInventoryHolder holder;
		int taskId = -1;

		InspectSession(UUID targetId, boolean enderChest, InspectInventoryHolder holder) {
			this.targetId = targetId;
			this.enderChest = enderChest;
			this.holder = holder;
		}
	}

	private static final class InspectInventoryHolder implements InventoryHolder {
		private final UUID viewerId;
		private Inventory inventory;

		InspectInventoryHolder(UUID viewerId) {
			this.viewerId = viewerId;
		}

		void setInventory(Inventory inventory) {
			this.inventory = inventory;
		}

		public Inventory getInventory() {
			return inventory;
		}

		UUID getViewerId() {
			return viewerId;
		}
	}

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        closeInspect(event.getPlayer().getUniqueId());
    }
}
