package me.gdib.core.modules.tab.presentation;

import java.util.Objects;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.kernel.ModuleContext;

public final class TabPresentationUpdater {

	private final ModuleContext context;

	private final TabPresentationSynchronizer synchronizer;

	private int taskId = -1;

	public TabPresentationUpdater(ModuleContext context, TabPresentationSynchronizer synchronizer) {
		this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");

		this.synchronizer = Objects.requireNonNull(synchronizer, "Synchronizer cannot be null");
	}

	public void start(long updateIntervalMillis) {

		if (updateIntervalMillis < 50) {
			throw new IllegalArgumentException("Update interval must be at least 50 milliseconds.");
		}

		if (isRunning()) {
			return;
		}

		long intervalTicks = Math.max(1L, (updateIntervalMillis + 49L) / 50L);

		taskId = context.runTimer(this::updateAll, intervalTicks, intervalTicks);
	}

	public void stop() {

		if (taskId == -1) {
			return;
		}

		context.cancelTask(taskId);
		taskId = -1;
	}

	public void updateAll() {
		synchronizer.synchronize();
	}

	public void updatePlayer(Player player) {
		Objects.requireNonNull(player, "Player cannot be null");

		if (!player.isOnline()) {
			return;
		}

		synchronizer.synchronize(player);
	}

	public void clearPlayer(Player player) {
		Objects.requireNonNull(player, "Player cannot be null");

		synchronizer.clear(player);
	}

	public void forgetPlayer(UUID playerId) {
		Objects.requireNonNull(playerId, "Player UUID cannot be null");

		synchronizer.forget(playerId);
	}

	/**
	 * Marks a player as joining. Must be called from the join event, before the
	 * server sends the player's ADD_PLAYER packets.
	 */
	public void markJoining(UUID playerId) {
		Objects.requireNonNull(playerId, "Player UUID cannot be null");

		synchronizer.markJoining(playerId);
	}

	/**
	 * Marks the end of the join started with {@link #markJoining(UUID)}.
	 */
	public void completeJoin(UUID playerId) {
		Objects.requireNonNull(playerId, "Player UUID cannot be null");

		synchronizer.completeJoin(playerId);
	}

	public boolean isRunning() {

		if (taskId == -1) {
			return false;
		}

		SchedulerManager schedulerManager = context.getService(SchedulerManager.class);

		return schedulerManager.isActive(taskId);
	}
}
