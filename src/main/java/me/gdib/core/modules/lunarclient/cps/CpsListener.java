package me.gdib.core.modules.lunarclient.cps;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Captures arm swings and right-click interactions for the CPS placeholder. */
public final class CpsListener implements Listener {
	private final CpsTracker tracker;

	public CpsListener(CpsTracker tracker) {
		this.tracker = tracker;
	}

	@EventHandler
	public void onArmSwing(PlayerAnimationEvent event) {
		if (event.getAnimationType() == PlayerAnimationType.ARM_SWING) {
			tracker.record(event.getPlayer().getUniqueId(), System.currentTimeMillis());
		}
	}

	@EventHandler
	public void onRightClick(PlayerInteractEvent event) {
		Action action = event.getAction();
		if (action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) {
			tracker.record(event.getPlayer().getUniqueId(), System.currentTimeMillis());
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		tracker.remove(event.getPlayer().getUniqueId());
	}
}
