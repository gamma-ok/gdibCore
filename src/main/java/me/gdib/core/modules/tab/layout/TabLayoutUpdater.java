package me.gdib.core.modules.tab.layout;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.common.player.PlayerManager;
import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.tab.layout.model.TabLayoutEntry;
import me.gdib.core.modules.tab.packet.TabLayoutPacketAdapter;

public final class TabLayoutUpdater {

	private final ModuleContext context;
	private final TabLayoutManager layoutManager;
	private final TabLayoutBuilder layoutBuilder;
	private final TabLayoutPacketAdapter packetAdapter;
	private final PlayerManager playerManager;

	private int taskId = -1;

	private long updateIntervalTicks;
	private long rotationElapsedTicks;
	private boolean shutdown;

	public TabLayoutUpdater(ModuleContext context, TabLayoutManager layoutManager, TabLayoutBuilder layoutBuilder,
			TabLayoutPacketAdapter packetAdapter, PlayerManager playerManager) {

		this.context = Objects.requireNonNull(context, "context cannot be null");
		this.layoutManager = Objects.requireNonNull(layoutManager, "layoutManager cannot be null");
		this.layoutBuilder = Objects.requireNonNull(layoutBuilder, "layoutBuilder cannot be null");
		this.packetAdapter = Objects.requireNonNull(packetAdapter, "packetAdapter cannot be null");
		this.playerManager = Objects.requireNonNull(playerManager, "playerManager cannot be null");
	}

	public void start(long updateIntervalMillis) {

		if (shutdown) {
			return;
		}

		if (updateIntervalMillis < 50) {
			throw new IllegalArgumentException("Update interval must be at least 50 milliseconds.");
		}

		if (isRunning()) {
			return;
		}

		updateIntervalTicks = Math.max(1L, (updateIntervalMillis + 49L) / 50L);
		rotationElapsedTicks = 0L;

		taskId = context.runTimer(this::runUpdateCycle, updateIntervalTicks, updateIntervalTicks);
	}

	private void runUpdateCycle() {

		updateRotation();

		updateAll();
	}

	private void updateRotation() {

		if (!layoutManager.isRotationEnabled()) {
			rotationElapsedTicks = 0L;
			return;
		}

		rotationElapsedTicks += updateIntervalTicks;

		long rotationIntervalTicks = layoutManager.getRotationIntervalTicks();

		if (rotationElapsedTicks < rotationIntervalTicks) {
			return;
		}

		rotationElapsedTicks %= rotationIntervalTicks;

		if (layoutManager.advancePage()) {
			context.getPlugin().getLogger()
					.fine("[gdibCore] TAB Layout: Changed to page " + layoutManager.getCurrentPage().getId());
		}
	}

	public void stop() {

		if (taskId == -1) {
			return;
		}

		context.cancelTask(taskId);
		taskId = -1;

		rotationElapsedTicks = 0L;
	}

	public void updateAll() {

		if (shutdown) {
			return;
		}

		Collection<Player> onlinePlayers = playerManager.getOnlinePlayers();

		if (onlinePlayers.isEmpty()) {
			return;
		}

		for (Player player : onlinePlayers) {

			if (player == null || !player.isOnline()) {
				continue;
			}

			List<TabLayoutEntry> entries = layoutBuilder.build(onlinePlayers, player);

			packetAdapter.updateLayout(player, entries);
		}
	}

	public void updatePlayer(Player player) {

		if (shutdown) {
			return;
		}

		Objects.requireNonNull(player, "player cannot be null");

		if (!player.isOnline()) {
			return;
		}

		Collection<Player> onlinePlayers = playerManager.getOnlinePlayers();

		List<TabLayoutEntry> entries = layoutBuilder.build(onlinePlayers, player);

		packetAdapter.updateLayout(player, entries);
	}

	public void clearPlayer(Player player) {

		Objects.requireNonNull(player, "player cannot be null");

		packetAdapter.clearLayout(player);
	}

	/**
	 * Permanently disables this updater instance. Optional consumers may still
	 * hold a reference after the TAB module is disabled, so future update calls
	 * become harmless no-ops.
	 */
	public void shutdown() {
		stop();
		shutdown = true;
	}

	public boolean isRunning() {

		if (taskId == -1) {
			return false;
		}

		SchedulerManager schedulerManager = context.getService(SchedulerManager.class);

		return schedulerManager.isActive(taskId);
	}
}
