package me.gdib.core.modules.tab.presentation.listener;

import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.tab.presentation.TabPresentationUpdater;

public final class TabPresentationListener implements Listener {

	private final ModuleContext context;

	private final TabPresentationUpdater updater;

	private boolean registered;

	public TabPresentationListener(ModuleContext context, TabPresentationUpdater updater) {
		this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");

		this.updater = Objects.requireNonNull(updater, "Updater cannot be null");
	}

	public void register() {

		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("TabPresentationListener must be registered " + "on the main thread.");
		}

		if (registered) {
			return;
		}

		Bukkit.getPluginManager().registerEvents(this, context.getPlugin());

		registered = true;
	}

	public void unregister() {

		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("TabPresentationListener must be unregistered " + "on the main thread.");
		}

		if (!registered) {
			return;
		}

		HandlerList.unregisterAll(this);
		registered = false;
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerJoin(PlayerJoinEvent event) {

		UUID joinedId = event.getPlayer().getUniqueId();

		// PlayerJoinEvent is fired before the server sends the ADD_PLAYER
		// packets of this join. Until those packets are sent, the clients
		// cannot apply UPDATE_DISPLAY_NAME for this player, so PlayerInfo
		// must neither send nor cache anything for it.
		updater.markJoining(joinedId);

		// Immediate synchronization. Providers that need the client to know
		// the player first (PlayerInfo) ignore the joining player here.
		updater.updateAll();

		// One tick later the join has completed on the main thread and the
		// ADD_PLAYER packets have already been queued.
		context.runLater(() -> {
			updater.completeJoin(joinedId);
			updater.updateAll();
		}, 1L);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {

		context.runLater(() -> updater.updateAll(), 1L);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerQuit(PlayerQuitEvent event) {

		// The quitting player is still online during this event.
		// Clear the viewer's teams before disconnecting.
		updater.clearPlayer(event.getPlayer());

		// Release the disconnected viewer's local state.
		updater.forgetPlayer(event.getPlayer().getUniqueId());

		// Update the remaining viewers without the departing player.
		context.runLater(() -> updater.updateAll(), 1L);
	}

	public boolean isRegistered() {
		return registered;
	}
}
