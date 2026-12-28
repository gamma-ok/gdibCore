package me.gdib.core.modules.koth.service;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import me.gdib.core.kernel.ModuleContext;

/**
 * Safe, fixed-capacity claim inventory. Unshown and unclaimed rewards remain
 * pending.
 */
public final class KothClaimMenuManager implements Listener {
	private final ModuleContext context;
	private final KothRewardService rewards;

	public KothClaimMenuManager(ModuleContext context, KothRewardService rewards) {
		this.context = context;
		this.rewards = rewards;
	}

	public void open(Player player) {
		me.gdib.core.common.message.MessageManager messages = context
				.getService(me.gdib.core.common.message.MessageManager.class);
		if (!rewards.isReady()) {
			messages.send(player, "koth.errors.loading", Collections.emptyMap());
			return;
		}
		if (!rewards.isClaimEnabled()) {
			messages.send(player, "koth.claim.disabled", Collections.emptyMap());
			return;
		}
		InventoryHolder holder = new ClaimHolder();
		org.bukkit.configuration.file.FileConfiguration cfg = context.getModuleConfig().getConfig();
		int rows = Math.max(1, Math.min(6, cfg.getInt("menus.claim.rows", 6)));
		String title = ChatColor.translateAlternateColorCodes('&',
				cfg.getString("menus.claim.title", "&8Pending KoTH Rewards"));
		Inventory inv = Bukkit.createInventory(holder, rows * 9, title);
		((ClaimHolder) holder).inventory = inv;
		List<KothRewardService.Pending> pending = rewards.getPending(player.getUniqueId());
		if (pending.isEmpty()) {
			messages.send(player, "koth.claim.empty", Collections.emptyMap());
			return;
		}
		int slot = 0;
		for (KothRewardService.Pending reward : pending) {
			if (slot >= inv.getSize())
				break;
			inv.setItem(slot, reward.item.clone());
			((ClaimHolder) holder).slots.put(slot, reward.id);
			slot++;
		}
		player.openInventory(inv);
	}

	@EventHandler
	public void onClick(InventoryClickEvent event) {
		if (!(event.getInventory().getHolder() instanceof ClaimHolder))
			return;
		event.setCancelled(true);
		if (!(event.getWhoClicked() instanceof Player) || event.getRawSlot() < 0
				|| event.getRawSlot() >= event.getInventory().getSize())
			return;
		if (event.getClick() != org.bukkit.event.inventory.ClickType.LEFT)
			return;
		ClaimHolder holder = (ClaimHolder) event.getInventory().getHolder();
		String id = holder.slots.get(event.getRawSlot());
		if (id == null)
			return;
		Player player = (Player) event.getWhoClicked();
		rewards.claim(player, id, success -> {
			if (!player.isOnline())
				return;
			if (success) {
				context.getService(me.gdib.core.common.message.MessageManager.class).send(player, "koth.claim.success",
						Collections.emptyMap());
				if (player.getOpenInventory().getTopInventory().getHolder() instanceof ClaimHolder) {
					player.closeInventory();
					open(player);
				}
			} else
				context.getService(me.gdib.core.common.message.MessageManager.class).send(player, "koth.claim.failed",
						Collections.emptyMap());
		});
	}

	@EventHandler
	public void onDrag(InventoryDragEvent event) {
		if (event.getInventory().getHolder() instanceof ClaimHolder)
			event.setCancelled(true);
	}

	public void shutdown() {
		for (Player player : Bukkit.getOnlinePlayers())
			if (player.getOpenInventory().getTopInventory().getHolder() instanceof ClaimHolder)
				player.closeInventory();
	}

	private static final class ClaimHolder implements InventoryHolder {
		private final Map<Integer, String> slots = new HashMap<>();
		private Inventory inventory;

		public Inventory getInventory() {
			return inventory;
		}
	}
}
