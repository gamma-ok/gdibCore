package me.gdib.core.modules.staffmode.listener;

import java.util.*;
import org.bukkit.*;
import org.bukkit.ChatColor;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.staffmode.service.*;
import me.gdib.core.modules.worlds.service.WorldsService;

public final class StaffModeListener implements Listener {
	private final Plugin plugin;
	private final StaffModeService staff;
	private final StaffItemManager items;
	private final StaffVanishService vanish;
	private final StaffSocialSpyService spy;
	private final StaffFreezeService freeze;
	private final StaffChatCommandBridge staffChat;
	private final MessageManager messages;
	private final WorldsService worlds;
	private final CombatService combat;
	private final StaffRandomTeleportService randomTeleport;
	private final org.bukkit.configuration.file.FileConfiguration config;
	private final Map<UUID, InspectSession> inspectSessions = new HashMap<>();
	private final Map<UUID, String> lastPrivateMessageTarget = new HashMap<>();

	public StaffModeListener(Plugin plugin, StaffModeService staff, StaffItemManager items, StaffVanishService vanish,
			StaffSocialSpyService spy, StaffFreezeService freeze, StaffChatCommandBridge staffChat,
			MessageManager messages, WorldsService worlds, CombatService combat,
			StaffRandomTeleportService randomTeleport, org.bukkit.configuration.file.FileConfiguration config) {
		this.plugin = plugin;
		this.staff = staff;
		this.items = items;
		this.vanish = vanish;
		this.spy = spy;
		this.freeze = freeze;
		this.staffChat = staffChat;
		this.messages = messages;
		this.worlds = worlds;
		this.combat = combat;
		this.randomTeleport = randomTeleport;
		this.config = config;
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onJoin(PlayerJoinEvent e) {
		Player player = e.getPlayer();
		staff.handleJoin(player);
		vanish.applyToJoining(player);
		vanish.refreshVisibility(player);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onQuit(PlayerQuitEvent e) {
		Player player = e.getPlayer();
		if (freeze.isFrozen(player) && config.getBoolean("freeze.logout.enabled", true)) {
			String command = config.getString("freeze.logout.command", "ban <player> 7d Disconnecting while frozen")
					.replace("<player>", player.getName());
			Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
			String notice = messages.get("freeze.left-while-frozen",
					Collections.singletonMap("player", player.getName()));
			for (Player online : Bukkit.getOnlinePlayers())
				if (online.hasPermission("gdib.staff"))
					online.sendMessage(notice);
		}
		staff.handleQuit(player);
		freeze.handleQuit(player);
		spy.setEnabled(player, false, false);
		staffChat.remove(player.getUniqueId());
		lastPrivateMessageTarget.remove(player.getUniqueId());
		closeInspect(player.getUniqueId());
	}

	/**
	 * StaffMode ends on death; its tools are removed from drops and the original
	 * player snapshot is restored after respawn.
	 */
	@EventHandler(priority = EventPriority.HIGHEST)
	public void onStaffModeDeath(PlayerDeathEvent e) {
		Player player = e.getEntity();
		if (!staff.isInStaffMode(player))
			return;
		Iterator<ItemStack> drops = e.getDrops().iterator();
		while (drops.hasNext()) {
			if (items.isStaffItem(drops.next()))
				drops.remove();
		}
		staff.handleDeath(player);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onStaffModeRespawn(PlayerRespawnEvent e) {
		staff.handleRespawn(e.getPlayer());
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onInteract(PlayerInteractEvent e) {
		Player p = e.getPlayer();
		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;
		ItemStack hand = e.getItem();
		String id = items.getItemId(hand);
		if (id == null)
			return;
		if (!items.isEnabled(id)) {
			e.setCancelled(true);
			return;
		}
		// Let WorldEdit receive its native wooden-axe selection events.
		if (id.equals("worldedit-axe"))
			return;
		e.setCancelled(true);
		Action a = e.getAction();
		boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
		boolean left = a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK;
		if (id.equals("compass")) {
			if (combat != null && combat.isInCombat(p)) {
				messages.send(p, "combat.command-blocked", Collections.<String, String>emptyMap());
				return;
			}
			if (right)
				phase(p);
			else if (left)
				p.setVelocity(p.getLocation().getDirection().normalize().multiply(1.5));
		} else if (id.equals("randomtp") && right)
			randomTeleport.teleport(p);
		else if (id.equals("vanish") && right) {
			if (!p.hasPermission("gdib.staffmode.vanish")) {
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
				return;
			}
			boolean next = !vanish.isVanished(p);
			if (next && combat != null && combat.isInCombat(p)) {
				messages.send(p, "combat.command-blocked", Collections.<String, String>emptyMap());
				return;
			}
			vanish.setVanished(p, next, true);
		} else if (id.equals("staff-online") && right) {
			if (!p.hasPermission("gdib.staffmode.inspect"))
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
			else
				openStaffList(p);
		} else if (id.equals("worldedit-axe")) {
			// The actual WorldEdit selection is handled by WorldEdit when installed; never
			// emulate it.
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onEntityInteract(PlayerInteractEntityEvent e) {
		Player p = e.getPlayer();
		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;
		String id = items.getItemId(p.getItemInHand());
		if (id == null || !items.isEnabled(id))
			return;
		if (!(e.getRightClicked() instanceof Player))
			return;
		Player target = (Player) e.getRightClicked();
		if (id.equals("inspect")) {
			e.setCancelled(true);
			if (p.hasPermission("gdib.staffmode.inspect"))
				openInspect(p, target);
			else
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
		}
		if (id.equals("freeze")) {
			e.setCancelled(true);
			toggleFreeze(p, target);
		}
	}

	private void toggleFreeze(Player staffer, Player target) {
		if (!staffer.hasPermission("gdib.staffmode.freeze")) {
			messages.send(staffer, "general.no-permission", Collections.<String, String>emptyMap());
			return;
		}
		if (target.equals(staffer)) {
			messages.send(staffer, "freeze.cannot-freeze-self", Collections.<String, String>emptyMap());
			return;
		}
		if (freeze.isFrozen(target)) {
			freeze.unfreeze(target);
			messages.send(target, "freeze.un-frozen.player", Collections.singletonMap("staff", staffer.getName()));
			Map<String, String> values = new HashMap<>();
			values.put("player", target.getName());
			values.put("staff", staffer.getName());
			messages.send(staffer, "freeze.un-frozen.staff", values);
			notifyStaff("freeze.un-frozen.staff", target.getName(), staffer.getName(), staffer);
			return;
		}
		if (target.hasPermission("gdib.staff")) {
			messages.send(staffer, "freeze.cannot-freeze-staff", Collections.<String, String>emptyMap());
			return;
		}
		freeze.freeze(staffer, target);
		messages.send(target, "freeze.frozen.player", Collections.singletonMap("staff", staffer.getName()));
		Map<String, String> values = new HashMap<>();
		values.put("player", target.getName());
		values.put("staff", staffer.getName());
		messages.send(staffer, "freeze.frozen.staff", values);
		notifyStaff("freeze.frozen.staff", target.getName(), staffer.getName(), staffer);
	}

	private void notifyStaff(String path, String target, String actor, Player actorPlayer) {
		Map<String, String> values = new HashMap<>();
		values.put("player", target);
		values.put("staff", actor);
		String message = messages.get(path, values);
		for (Player online : Bukkit.getOnlinePlayers())
			if (online.hasPermission("gdib.staff") && !online.equals(actorPlayer))
				online.sendMessage(message);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onMove(PlayerMoveEvent e) {
		if (!freeze.isFrozen(e.getPlayer()) || e.getTo() == null)
			return;
		Location from = freeze.getFrozenLocation(e.getPlayer()), to = e.getTo();
		if (from == null)
			return;
		if (!from.getWorld().equals(to.getWorld()) || Math.abs(from.getX() - to.getX()) > 0.0001
				|| Math.abs(from.getY() - to.getY()) > 0.0001 || Math.abs(from.getZ() - to.getZ()) > 0.0001) {
			Location fixed = from.clone();
			fixed.setYaw(to.getYaw());
			fixed.setPitch(to.getPitch());
			e.setTo(fixed);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onDamage(EntityDamageEvent e) {
		if (e.getEntity() instanceof Player && freeze.isFrozen((Player) e.getEntity()))
			e.setCancelled(true);
		if (e instanceof EntityDamageByEntityEvent) {
			EntityDamageByEntityEvent d = (EntityDamageByEntityEvent) e;
			Player attacker = resolvePlayer(d.getDamager());
			if (attacker != null && freeze.isFrozen(attacker))
				d.setCancelled(true);
			if (attacker != null) {
				boolean staffModeAttackAllowed = staff.isInStaffMode(attacker)
						&& attacker.hasPermission("gdib.staffmode.attack");
				if (vanish.isVanished(attacker) && !staffModeAttackAllowed) {
					d.setCancelled(true);
					messages.send(attacker, "vanish.blocked-action", Collections.<String, String>emptyMap());
				} else if (staff.isInStaffMode(attacker) && !staffModeAttackAllowed) {
					d.setCancelled(true);
				}
			}
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onProjectileLaunch(ProjectileLaunchEvent e) {
		if (!(e.getEntity().getShooter() instanceof Player))
			return;
		Player shooter = (Player) e.getEntity().getShooter();
		if (freeze.isFrozen(shooter)) {
			e.setCancelled(true);
			return;
		}
		boolean staffModeAttackAllowed = staff.isInStaffMode(shooter) && shooter.hasPermission("gdib.staffmode.attack");
		if (vanish.isVanished(shooter) && !staffModeAttackAllowed) {
			e.setCancelled(true);
			messages.send(shooter, "vanish.blocked-action", Collections.<String, String>emptyMap());
			return;
		}
		if (staff.isInStaffMode(shooter) && !staffModeAttackAllowed)
			e.setCancelled(true);
	}

	private Player resolvePlayer(Entity entity) {
		if (entity instanceof Player)
			return (Player) entity;
		if (entity instanceof Projectile && ((Projectile) entity).getShooter() instanceof Player)
			return (Player) ((Projectile) entity).getShooter();
		return null;
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onInventoryClick(InventoryClickEvent e) {
		if (!(e.getWhoClicked() instanceof Player))
			return;
		Player p = (Player) e.getWhoClicked();
		InspectSession inspect = inspectSessions.get(p.getUniqueId());
		if (inspect != null && isInspectView(p, inspect)) {
			// Inspect and Ender Chest are read-only. Preserve the cursor and reject
			// every action except a plain left/right click on the Ender Chest icon.
			ItemStack cursorBefore = cloneItem(e.getCursor());
			e.setCancelled(true);
			e.setCursor(cloneItem(cursorBefore));
			if (!p.hasPermission("gdib.staffmode.inspect")
					|| (inspect.enderChest && !p.hasPermission("gdib.staffmode.inspect.enderchest"))) {
				closeInspect(p.getUniqueId());
				p.closeInventory();
				messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
				return;
			}
			if (!inspect.enderChest && e.getRawSlot() == 44 && isNormalInspectActivation(e)) {
				Player target = Bukkit.getPlayer(inspect.targetId);
				if (!p.hasPermission("gdib.staffmode.inspect.enderchest")) {
					messages.send(p, "general.no-permission", Collections.<String, String>emptyMap());
				} else if (target != null && target.isOnline()) {
					openEnderChest(p, target);
				}
			}
			resyncInspectCursor(p, cursorBefore);
			return;
		}
		String staffTitle = color(config.getString("staff-list.title", "&8Staff Online"));
		if (e.getView().getTitle().equals(staffTitle))
			return;
		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			resyncInventory(p);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;

		if (touchesProtectedHotbar(e) || items.isStaffItem(e.getCurrentItem()) || items.isStaffItem(e.getCursor())) {
			cancelProtectedInteraction(p, e);
			return;
		}
		boolean bottom = e.getClickedInventory() != null
				&& e.getClickedInventory().equals(e.getView().getBottomInventory());
		if (!bottom && e.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
			e.setCancelled(true);
			resyncInventory(p);
			return;
		}
		if (!p.hasPermission("gdib.staffmode.creative")) {
			e.setCancelled(true);
			resyncInventory(p);
			return;
		}
		if (e.getClick() == ClickType.DOUBLE_CLICK) {
			for (ItemStack content : p.getInventory().getContents()) {
				if (items.isStaffItem(content)) {
					e.setCancelled(true);
					resyncInventory(p);
					return;
				}
			}
		}
	}

	private boolean isNormalInspectActivation(InventoryClickEvent event) {
		ClickType click = event.getClick();
		return (click == ClickType.LEFT || click == ClickType.RIGHT) && (event.getAction() == InventoryAction.PICKUP_ALL
				|| event.getAction() == InventoryAction.PICKUP_HALF);
	}

	private boolean touchesProtectedHotbar(InventoryClickEvent e) {
		Set<Integer> protectedSlots = items.getProtectedSlots();
		if (protectedSlots.isEmpty())
			return false;
		int hotbarButton = e.getHotbarButton();
		if ((e.getClick() == ClickType.NUMBER_KEY || e.getAction() == InventoryAction.HOTBAR_SWAP
				|| e.getAction() == InventoryAction.HOTBAR_MOVE_AND_READD) && hotbarButton >= 0
				&& protectedSlots.contains(hotbarButton))
			return true;

		Inventory clicked = e.getClickedInventory();
		int slot = e.getSlot();
		int rawSlot = e.getRawSlot();
		if ((clicked instanceof PlayerInventory || e.getSlotType() == InventoryType.SlotType.QUICKBAR) && slot >= 0
				&& slot <= 8 && protectedSlots.contains(slot))
			return true;

		// Creative inventory exposes the hotbar as raw/local slots 36..44 in 1.8.
		// Forks differ in InventoryView#getType() and getSlot(), so use all signals.
		boolean playerInventorySlot = clicked instanceof PlayerInventory
				|| e.getSlotType() == InventoryType.SlotType.QUICKBAR
				|| e.getView().getType() == InventoryType.CREATIVE;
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

	private ItemStack cloneItem(ItemStack item) {
		return item == null ? null : item.clone();
	}

	private void cancelProtectedInteraction(Player player, InventoryClickEvent event) {
		ItemStack cursorBefore = cloneItem(event.getCursor());
		if (items.isStaffItem(cursorBefore))
			cursorBefore = null;
		event.setCancelled(true);
		event.setCursor(cloneItem(cursorBefore));
		boolean creativeInventory = event.getView().getType() == InventoryType.CREATIVE;
		restoreProtectedStaffItems(player, cursorBefore, creativeInventory);
	}

	private void resyncInspectCursor(final Player player, final ItemStack cursorSnapshot) {
		if (player == null || !player.isOnline())
			return;
		Bukkit.getScheduler().runTask(plugin, new Runnable() {
			@Override
			public void run() {
				if (!player.isOnline())
					return;
				player.setItemOnCursor(cursorSnapshot == null ? null : cursorSnapshot.clone());
				player.updateInventory();
			}
		});
	}

	private void resyncInventory(final Player player) {
		if (player == null || !player.isOnline())
			return;
		player.updateInventory();
		Bukkit.getScheduler().runTask(plugin, new Runnable() {
			@Override
			public void run() {
				if (player.isOnline())
					player.updateInventory();
			}
		});
	}

	private void restoreProtectedStaffItems(final Player player, final ItemStack cursorSnapshot) {
		restoreProtectedStaffItems(player, cursorSnapshot, false);
	}

	private void restoreProtectedStaffItems(final Player player, final ItemStack cursorSnapshot,
			final boolean closeCreativeInventory) {
		resyncInventory(player);
		Bukkit.getScheduler().runTask(plugin, new Runnable() {
			@Override
			public void run() {
				if (!player.isOnline() || !staff.isInStaffMode(player))
					return;
				// In 1.8 creative mode the client can retain a predicted cursor stack
				// even after the server cancels the click. Closing the creative window
				// forces a full authoritative inventory resync for protected slots.
				if (closeCreativeInventory && player.getOpenInventory().getType() == InventoryType.CREATIVE) {
					player.closeInventory();
				}
				player.setItemOnCursor(cursorSnapshot == null ? null : cursorSnapshot.clone());
				items.removeStaffItems(player);
				items.give(player, vanish.isVanished(player));
				player.updateInventory();
			}
		});
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onDrag(InventoryDragEvent e) {
		if (!(e.getWhoClicked() instanceof Player))
			return;
		Player p = (Player) e.getWhoClicked();
		InspectSession inspect = inspectSessions.get(p.getUniqueId());
		if (inspect != null && isInspectView(p, inspect)) {
			ItemStack cursorBefore = cloneItem(e.getOldCursor());
			e.setCancelled(true);
			resyncInspectCursor(p, cursorBefore);
			return;
		}
		String staffTitle = color(config.getString("staff-list.title", "&8Staff Online"));
		if (e.getView().getTitle().equals(staffTitle) || freeze.isFrozen(p)) {
			e.setCancelled(true);
			resyncInventory(p);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;

		ItemStack dragCursor = cloneItem(e.getOldCursor());
		if (items.isStaffItem(dragCursor))
			dragCursor = null;
		if (items.isStaffItem(e.getOldCursor())) {
			e.setCancelled(true);
			restoreProtectedStaffItems(p, dragCursor);
			return;
		}
		int topSize = e.getView().getTopInventory().getSize();
		for (int rawSlot : e.getRawSlots()) {
			if (e.getView().getType() == InventoryType.CREATIVE && rawSlot >= 36 && rawSlot <= 44
					&& items.getProtectedSlots().contains(rawSlot - 36)) {
				e.setCancelled(true);
				restoreProtectedStaffItems(p, dragCursor);
				return;
			}
			if (rawSlot >= topSize) {
				int hotbarSlot = rawSlot - topSize;
				if (hotbarSlot >= 0 && hotbarSlot <= 8 && items.getProtectedSlots().contains(hotbarSlot)) {
					e.setCancelled(true);
					restoreProtectedStaffItems(p, dragCursor);
					return;
				}
			}
		}
		if (!p.hasPermission("gdib.staffmode.creative")) {
			e.setCancelled(true);
			resyncInventory(p);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onConsume(PlayerItemConsumeEvent e) {
		if (freeze.isFrozen(e.getPlayer()))
			e.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onDrop(PlayerDropItemEvent e) {
		Player p = e.getPlayer();
		InspectSession inspect = inspectSessions.get(p.getUniqueId());
		if (inspect != null && isInspectView(p, inspect)) {
			e.setCancelled(true);
			resyncInventory(p);
			return;
		}
		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			return;
		}
		if (staff.isInStaffMode(p)
				&& (!p.hasPermission("gdib.staffmode.creative") || items.isStaffItem(e.getItemDrop().getItemStack()))) {
			e.setCancelled(true);
			if (items.isStaffItem(e.getItemDrop().getItemStack())) {
				restoreProtectedStaffItems(p, null);
			} else {
				resyncInventory(p);
			}
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onPickup(PlayerPickupItemEvent e) {
		Player p = e.getPlayer();

		if (freeze.isFrozen(p)) {
			e.setCancelled(true);
			return;
		}

		if (!staff.isInStaffMode(p)) {
			return;
		}

		// Sin permiso, no puede recoger objetos.
		if (!p.hasPermission("gdib.staffmode.creative")) {
			e.setCancelled(true);
			return;
		}

		// Evitar recoger objetos que pertenezcan al StaffMode.
		if (items.isStaffItem(e.getItem().getItemStack())) {
			e.setCancelled(true);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onCreative(InventoryCreativeEvent e) {
		if (!(e.getWhoClicked() instanceof Player))
			return;
		Player p = (Player) e.getWhoClicked();
		InspectSession inspect = inspectSessions.get(p.getUniqueId());
		if (inspect != null && isInspectView(p, inspect)) {
			// Creative packets must never move the Ender Chest icon or inspected contents.
			ItemStack cursorBefore = cloneItem(e.getCursor());
			e.setCancelled(true);
			e.setCursor(cloneItem(cursorBefore));
			resyncInspectCursor(p, cursorBefore);
			return;
		}
		if (!staff.isInStaffMode(p))
			return;

		boolean protectedSlot = touchesProtectedHotbar(e);
		boolean staffToolOnEvent = items.isStaffItem(e.getCurrentItem()) || items.isStaffItem(e.getCursor())
				|| items.isStaffItem(p.getItemOnCursor());
		if (protectedSlot || staffToolOnEvent || !p.hasPermission("gdib.staffmode.creative")) {
			cancelProtectedInteraction(p, e);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onCommand(PlayerCommandPreprocessEvent e) {
		Player p = e.getPlayer();
		String raw = e.getMessage().substring(1);
		String[] parts = raw.split(" ", 3);
		String command = parts[0].toLowerCase(Locale.ROOT);
		if (freeze.isFrozen(p)) {
			List<String> allowed = config.getStringList("freeze.allowed-commands");
			if (allowed.stream().noneMatch(command::equalsIgnoreCase)) {
				e.setCancelled(true);
				return;
			}
		}
		List<String> spyCommands = config.getStringList("socialspy.commands");
		if (spyCommands.isEmpty())
			spyCommands = Arrays.asList("msg", "tell", "r", "reply");
		if (parts.length >= 2 && spyCommands.stream().anyMatch(command::equalsIgnoreCase)) {
			boolean reply = command.equalsIgnoreCase("r") || command.equalsIgnoreCase("reply");
			String target = reply ? lastPrivateMessageTarget.getOrDefault(p.getUniqueId(), "(reply)") : parts[1];
			String message = reply ? raw.substring(parts[0].length()).trim() : (parts.length == 3 ? parts[2] : "");
			if (!reply) {
				Player recipient = Bukkit.getPlayerExact(target);
				lastPrivateMessageTarget.put(p.getUniqueId(), target);
				if (recipient != null)
					lastPrivateMessageTarget.put(recipient.getUniqueId(), p.getName());
			}
			spy.relay(p, target, message);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onChat(AsyncPlayerChatEvent e) {
		Player p = e.getPlayer();
		if (staffChat.isEnabled(p)) {
			e.setCancelled(true);
			String msg = e.getMessage();
			Bukkit.getScheduler().runTask(plugin, () -> staffChat.send(p, msg));
		}
	}

	private void phase(Player p) {
		Location eye = p.getEyeLocation();
		Vector dir = eye.getDirection().normalize();
		for (int i = 1; i <= 20; i++) {
			Location check = eye.clone().add(dir.clone().multiply(i * .5));
			if (check.getBlock().getType() == Material.AIR) {
				Location dest = check.clone();
				dest.setYaw(p.getLocation().getYaw());
				dest.setPitch(p.getLocation().getPitch());
				if (worlds == null || worlds.isWorldAllowed(dest.getWorld()))
					p.teleport(dest);
				return;
			}
		}
		Location dest = eye.clone().add(dir.multiply(2));
		dest.setYaw(p.getLocation().getYaw());
		dest.setPitch(p.getLocation().getPitch());
		if (worlds == null || worlds.isWorldAllowed(dest.getWorld()))
			p.teleport(dest);
	}

	public void openInspect(Player viewer, Player target) {
		if (viewer == null || target == null || !viewer.isOnline() || !target.isOnline())
			return;
		closeInspect(viewer.getUniqueId());
		String title = color(
				config.getString("inspect.title", "&8Inspect: &e%player%").replace("%player%", target.getName()));
		InspectInventoryHolder holder = new InspectInventoryHolder(viewer.getUniqueId(), target.getUniqueId(), false);
		Inventory inv = Bukkit.createInventory(holder, 45, title);
		holder.setInventory(inv);
		renderInspect(inv, target);
		viewer.openInventory(inv);
		startInspectSession(viewer, target, inv, false, holder);
	}

	private void openEnderChest(Player viewer, Player target) {
		if (!viewer.hasPermission("gdib.staffmode.inspect")
				|| !viewer.hasPermission("gdib.staffmode.inspect.enderchest")) {
			messages.send(viewer, "general.no-permission", Collections.<String, String>emptyMap());
			return;
		}
		if (target == null || !target.isOnline())
			return;
		closeInspect(viewer.getUniqueId());
		String title = color(config.getString("inspect.enderchest.title", "&8Ender Chest: &e%player%")
				.replace("%player%", target.getName()));
		InspectInventoryHolder holder = new InspectInventoryHolder(viewer.getUniqueId(), target.getUniqueId(), true);
		Inventory inv = Bukkit.createInventory(holder, 27, title);
		holder.setInventory(inv);
		renderEnderChest(inv, target);
		viewer.openInventory(inv);
		startInspectSession(viewer, target, inv, true, holder);
	}

	private void startInspectSession(Player viewer, Player target, Inventory inventory, boolean enderChest,
			InspectInventoryHolder holder) {
		InspectSession session = new InspectSession(target.getUniqueId(), inventory, enderChest, holder);
		inspectSessions.put(viewer.getUniqueId(), session);
		session.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
			if (!viewer.isOnline() || !target.isOnline() || !isInspectView(viewer, session)) {
				closeInspect(viewer.getUniqueId());
				return;
			}
			boolean hasInspectPermission = viewer.hasPermission("gdib.staffmode.inspect");
			boolean hasEnderChestPermission = viewer.hasPermission("gdib.staffmode.inspect.enderchest");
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

	private boolean isInspectView(Player viewer, InspectSession session) {
		if (viewer == null || session == null || !viewer.isOnline())
			return false;
		Inventory top = viewer.getOpenInventory().getTopInventory();
		return top != null && top.getHolder() == session.holder
				&& session.holder.getViewerId().equals(viewer.getUniqueId());
	}

	private void closeInspect(UUID viewerId) {
		InspectSession session = inspectSessions.remove(viewerId);
		if (session != null && session.task != null)
			session.task.cancel();
	}

	public void shutdown() {
		for (InspectSession session : inspectSessions.values()) {
			if (session.task != null)
				session.task.cancel();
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
			String line = raw.replace("%health%", String.format(Locale.US, "%.1f", target.getHealth()))
					.replace("%max_health%", String.format(Locale.US, "%.1f", target.getMaxHealth()))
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
		final Inventory inventory;
		final boolean enderChest;
		final InspectInventoryHolder holder;
		BukkitTask task;

		InspectSession(UUID targetId, Inventory inventory, boolean enderChest, InspectInventoryHolder holder) {
			this.targetId = targetId;
			this.inventory = inventory;
			this.enderChest = enderChest;
			this.holder = holder;
		}
	}

	private static final class InspectInventoryHolder implements InventoryHolder {
		private final UUID viewerId;
		private final UUID targetId;
		private final boolean enderChest;
		private Inventory inventory;

		InspectInventoryHolder(UUID viewerId, UUID targetId, boolean enderChest) {
			this.viewerId = viewerId;
			this.targetId = targetId;
			this.enderChest = enderChest;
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

		UUID getTargetId() {
			return targetId;
		}

		boolean isEnderChest() {
			return enderChest;
		}
	}

	private void openStaffList(Player viewer) {
		int rows = Math.max(1, Math.min(6, config.getInt("staff-list.rows", 3)));
		String title = ChatColor.translateAlternateColorCodes('&',
				config.getString("staff-list.title", "&8Staff Online"));
		Inventory inv = Bukkit.createInventory(null, rows * 9, title);
		int slot = 0;
		for (Player target : Bukkit.getOnlinePlayers())
			if (target.hasPermission("gdib.staff") && slot < inv.getSize()) {
				ItemStack head = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
				org.bukkit.inventory.meta.SkullMeta meta = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
				meta.setOwner(target.getName());
				List<String> lines = new ArrayList<>();
				String rank = resolveRank(target);
				for (String raw : config.getStringList("staff-list.info.lore")) {
					String line = raw.replace("%player%", target.getName()).replace("%luckperms_prefix%", rank)
							.replace("<staffmode-status>", status(staff.isInStaffMode(target)))
							.replace("<staffchat-status>", staffChat.isEnabled(target) ? status(true) : status(false))
							.replace("<socialspy-status>", spy.isEnabled(target) ? status(true) : status(false))
							.replace("<vanish-status>", status(vanish.isVanished(target)));
					lines.add(ChatColor.translateAlternateColorCodes('&', line));
				}
				// Minecraft 1.8 always shows displayName as the first tooltip line.
				// Reuse the first configured info.lore line as the item name.
				if (!lines.isEmpty()) {
					meta.setDisplayName(lines.get(0));
					meta.setLore(lines.size() > 1 ? new ArrayList<String>(lines.subList(1, lines.size()))
							: Collections.<String>emptyList());
				} else {
					meta.setDisplayName(ChatColor.RESET.toString());
					meta.setLore(Collections.<String>emptyList());
				}
				head.setItemMeta(meta);
				inv.setItem(slot++, head);
			}
		if (config.getBoolean("staff-list.fill-empty-slots", false)) {
			ItemStack filler = new ItemStack(Material.STAINED_GLASS_PANE, 1, (short) 7);
			ItemMeta fm = filler.getItemMeta();
			fm.setDisplayName(" ");
			filler.setItemMeta(fm);
			for (int i = 0; i < inv.getSize(); i++)
				if (inv.getItem(i) == null)
					inv.setItem(i, filler);
		}
		viewer.openInventory(inv);
	}

	private String status(boolean enabled) {
		return messages.get(enabled ? "status.enabled" : "status.disabled");
	}

	private String resolveRank(Player target) {
		if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI"))
			return target.getName();
		try {
			Class<?> api = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
			Object value = api.getMethod("setPlaceholders", org.bukkit.OfflinePlayer.class, String.class).invoke(null,
					target, "%luckperms_prefix%");
			return value == null || value.toString().equals("%luckperms_prefix%") ? target.getName() : value.toString();
		} catch (Exception ignored) {
			return target.getName();
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
	public void onGuiClick(InventoryClickEvent e) {
		if (!(e.getWhoClicked() instanceof Player))
			return;
		Player p = (Player) e.getWhoClicked();
		String title = e.getView().getTitle();
		String staffTitle = ChatColor.translateAlternateColorCodes('&',
				config.getString("staff-list.title", "&8Staff Online"));
		if (title.equals(staffTitle)) {
			e.setCancelled(true);
			if (!p.hasPermission("gdib.staffmode.teleport"))
				return;
			ItemStack it = e.getCurrentItem();
			if (it == null || !it.hasItemMeta())
				return;
			String name = null;
			if (it.getItemMeta() instanceof org.bukkit.inventory.meta.SkullMeta) {
				name = ((org.bukkit.inventory.meta.SkullMeta) it.getItemMeta()).getOwner();
			}
			if (name == null || name.trim().isEmpty()) {
				name = ChatColor.stripColor(it.getItemMeta().getDisplayName());
			}
			Player target = Bukkit.getPlayerExact(name);
			if (target != null && (worlds == null || worlds.isWorldAllowed(target.getWorld()))
					&& (combat == null || !combat.isInCombat(p)))
				p.teleport(target.getLocation());
		}
	}

	/** Minimal adapter to avoid a command package dependency cycle. */
	public interface StaffChatCommandBridge {
		boolean isEnabled(Player p);

		void send(Player p, String message);

		void remove(UUID id);
	}
}
