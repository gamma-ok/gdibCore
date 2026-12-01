package me.gdib.core.modules.tab.belowname;

import java.util.Objects;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import me.gdib.core.kernel.ModuleContext;

public final class BelowNameObjectiveListener implements Listener {

	private final ModuleContext context;
	private final BelowNameObjectiveUpdater updater;

	public BelowNameObjectiveListener(ModuleContext context, BelowNameObjectiveUpdater updater) {

		this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");

		this.updater = Objects.requireNonNull(updater, "BelowNameObjectiveUpdater cannot be null");
	}

	/**
	 * Registers this listener.
	 */
	public void register() {

		if (!org.bukkit.Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("Listener registration must run on the main thread");
		}

		org.bukkit.Bukkit.getPluginManager().registerEvents(this, context.getPlugin());
	}

	/**
	 * Unregisters this listener.
	 */
	public void unregister() {
		HandlerList.unregisterAll(this);
	}

	/**
	 * Initializes the objective for a newly connected player.
	 */
	@EventHandler
	public void onPlayerJoin(PlayerJoinEvent event) {

		Player player = event.getPlayer();

		context.runLater(() -> {

			if (!player.isOnline()) {
				return;
			}

			updater.registerViewer(player);
			updater.updateAll();

		}, 1L);
	}

	/**
	 * Removes the objective from a departing viewer.
	 */
	@EventHandler
	public void onPlayerQuit(PlayerQuitEvent event) {

		Player player = event.getPlayer();

		updater.unregisterViewer(player);

		context.runLater(updater::updateAll, 1L);
	}

	/**
	 * Updates health after a player receives damage.
	 */
	@EventHandler
	public void onEntityDamage(EntityDamageEvent event) {

		if (!(event.getEntity() instanceof Player)) {
			return;
		}

		Player player = (Player) event.getEntity();

		context.runLater(() -> {

			if (player.isOnline()) {
				updater.updatePlayer(player);
			}

		}, 1L);
	}

	/**
	 * Updates health after a player regenerates health.
	 */
	@EventHandler
	public void onEntityRegainHealth(EntityRegainHealthEvent event) {

		if (!(event.getEntity() instanceof Player)) {
			return;
		}

		Player player = (Player) event.getEntity();

		context.runLater(() -> {

			if (player.isOnline()) {
				updater.updatePlayer(player);
			}

		}, 1L);
	}

	/**
	 * Updates health after a player respawns.
	 */
	@EventHandler
	public void onPlayerRespawn(PlayerRespawnEvent event) {

		Player player = event.getPlayer();

		context.runLater(() -> {

			if (player.isOnline()) {
				updater.updatePlayer(player);
			}

		}, 1L);
	}
}
