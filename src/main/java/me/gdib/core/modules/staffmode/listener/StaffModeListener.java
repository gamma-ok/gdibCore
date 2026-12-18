package me.gdib.core.modules.staffmode.listener;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.staffmode.service.*;

public final class StaffModeListener implements Listener {
	private final ModuleContext context;
	private final StaffModeService staff;
	private final StaffItemManager items;
	private final StaffVanishService vanish;
	private final StaffSocialSpyService spy;
	private final StaffFreezeService freeze;
	private final StaffChatBridge staffChat;
	private final MessageManager messages;
	private final org.bukkit.configuration.file.FileConfiguration config;
	private final Map<UUID, String> lastPrivateMessageTarget = new HashMap<>();

	public StaffModeListener(ModuleContext context, StaffModeService staff, StaffItemManager items,
			StaffVanishService vanish, StaffSocialSpyService spy, StaffFreezeService freeze, StaffChatBridge staffChat,
			MessageManager messages, org.bukkit.configuration.file.FileConfiguration config) {
		this.context = context;
		this.staff = staff;
		this.items = items;
		this.vanish = vanish;
		this.spy = spy;
		this.freeze = freeze;
		this.staffChat = staffChat;
		this.messages = messages;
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
			context.runSync(() -> staffChat.send(p, msg));
		}
	}

}
