package me.gdib.core.modules.tab.belowname;

import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.kernel.ModuleContext;

public final class BelowNameObjectiveUpdater {

	private final ModuleContext context;
	private final BelowNameObjectiveManager manager;

	private int taskId = -1;

	public BelowNameObjectiveUpdater(ModuleContext context, BelowNameObjectiveManager manager) {

		this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");

		this.manager = Objects.requireNonNull(manager, "BelowNameObjectiveManager cannot be null");
	}

	/**
	 * Starts periodic objective updates.
	 */
	public void start(long intervalTicks) {

		if (taskId != -1) {
			return;
		}

		if (intervalTicks <= 0L) {
			throw new IllegalArgumentException("Update interval must be greater than zero");
		}

		taskId = context.runTimer(manager::updateAll, intervalTicks, intervalTicks);
	}

	/**
	 * Stops periodic objective updates.
	 */
	public void stop() {

		if (taskId == -1) {
			return;
		}

		context.cancelTask(taskId);
		taskId = -1;
	}

	public void updateAll() {
		manager.updateAll();
	}

	public void updatePlayer(Player player) {
		manager.updatePlayer(player);
	}

	public void registerViewer(Player viewer) {
		manager.registerViewer(viewer);
	}

	public void unregisterViewer(Player viewer) {
		manager.unregisterViewer(viewer);
	}

	public void shutdown() {

		stop();
		manager.shutdown();
	}
}
