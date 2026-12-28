package me.gdib.core.modules.koth.listener;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import me.gdib.core.modules.koth.service.KothManager;

public final class KothListener implements Listener {
	private final KothManager manager;

	public KothListener(KothManager manager) {
		this.manager = manager;
	}

	@EventHandler
	public void onMove(PlayerMoveEvent event) {
		Location from = event.getFrom(), to = event.getTo();
		if (event.isCancelled() || to == null || from.getWorld() == null || to.getWorld() == null)
			return;
		if (from.getWorld().equals(to.getWorld()) && from.getBlockX() == to.getBlockX()
				&& from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ())
			return;
		Player p = event.getPlayer();
		for (KothManager.KothEvent active : manager.getEvents()) {
			boolean was = active.definition.contains(from), now = active.definition.contains(to);
			if (!was && now && active.capturer == null)
				manager.beginCapture(active, p);
			else if (was && !now)
				manager.leaveRegion(p, active);
		}
	}

	@EventHandler
	public void onInteract(PlayerInteractEvent event) {
		if (event.getClickedBlock() == null || !manager.isSelectionWand(event.getPlayer(), event.getItem()))
			return;
		Action action = event.getAction();
		if (action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK)
			return;
		event.setCancelled(true);
		manager.selectPoint(event.getPlayer(), event.getClickedBlock().getLocation(),
				action == Action.LEFT_CLICK_BLOCK);
	}

	@EventHandler
	public void onDeath(PlayerDeathEvent event) {
		manager.onQuit(event.getEntity());
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		manager.onJoin(event.getPlayer());
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		manager.onQuit(event.getPlayer());
		manager.onWandDisconnect(event.getPlayer());
	}

	@EventHandler
	public void onTeleport(PlayerTeleportEvent event) {
		// Any teleport cancels an in-progress capture, including teleports that
		// begin and end inside the same KoTH region.
		manager.onTeleport(event.getPlayer());
	}

	@EventHandler
	public void onWorld(PlayerChangedWorldEvent event) {
		manager.onQuit(event.getPlayer());
		manager.onJoin(event.getPlayer());
	}
}
