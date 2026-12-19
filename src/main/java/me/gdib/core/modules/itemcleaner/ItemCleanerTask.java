package me.gdib.core.modules.itemcleaner;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;

/** One-second countdown for the global automatic cleanup cycle. */
public final class ItemCleanerTask implements Runnable {

	private final ModuleContext context;
	private final ItemCleanerManager manager;
	private final MessageManager messages;
	private final int interval;
	private final boolean warningsEnabled;
	private final Set<Integer> warningTimes;
	private int remaining;
	private int taskId = -1;

	public ItemCleanerTask(ModuleContext context, ItemCleanerManager manager, MessageManager messages, int interval,
			boolean warningsEnabled, Set<Integer> warningTimes) {
		if (context == null || manager == null || messages == null || interval < 1)
			throw new IllegalArgumentException("Invalid ItemCleaner task configuration");
		this.context = context;
		this.manager = manager;
		this.messages = messages;
		this.interval = interval;
		this.warningsEnabled = warningsEnabled;
		this.warningTimes = warningTimes == null ? Collections.<Integer>emptySet()
				: Collections.unmodifiableSet(new TreeSet<>(warningTimes));
		this.remaining = interval;
	}

	public void start() {
		if (taskId >= 0)
			return;
		if (warningsEnabled && warningTimes.contains(interval)) {
			broadcastWarning(interval);
		}
		taskId = context.runTimer(this, 20L, 20L);
	}

	@Override
	public void run() {
		if (remaining > 0)
			remaining--;

		if (warningsEnabled && warningTimes.contains(remaining)) {
			broadcastWarning(remaining);
		}

		if (remaining <= 0) {
			manager.broadcastResult(manager.clearAllWorlds());
			remaining = interval;
		}
	}

	private void broadcastWarning(int seconds) {
		messages.broadcast(
				messages.get("item-cleaner.warning", Collections.singletonMap("time", String.valueOf(seconds))));
	}

	public void stop() {
		if (taskId >= 0) {
			context.cancelTask(taskId);
			taskId = -1;
		}
	}

	public int getRemainingSeconds() {
		return remaining;
	}
}
