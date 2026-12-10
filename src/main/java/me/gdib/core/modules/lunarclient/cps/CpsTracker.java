package me.gdib.core.modules.lunarclient.cps;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tracks clicks in a rolling one-second window on the Bukkit primary thread.
 */
public final class CpsTracker {
	private static final long WINDOW_MILLIS = 1000L;
	private final Map<UUID, Deque<Long>> clicks = new HashMap<>();

	public void record(UUID playerId, long timestamp) {
		if (playerId == null)
			return;
		Deque<Long> samples = clicks.get(playerId);
		if (samples == null) {
			samples = new ArrayDeque<>();
			clicks.put(playerId, samples);
		}
		prune(samples, timestamp);
		samples.addLast(timestamp);
	}

	public int getCps(UUID playerId, long now) {
		Deque<Long> samples = clicks.get(playerId);
		if (samples == null)
			return 0;
		prune(samples, now);
		if (samples.isEmpty()) {
			clicks.remove(playerId);
			return 0;
		}
		return samples.size();
	}

	public void remove(UUID playerId) {
		if (playerId != null)
			clicks.remove(playerId);
	}

	public void clear() {
		clicks.clear();
	}

	private void prune(Deque<Long> samples, long now) {
		long cutoff = now - WINDOW_MILLIS;
		while (!samples.isEmpty() && samples.peekFirst() < cutoff)
			samples.removeFirst();
	}
}
