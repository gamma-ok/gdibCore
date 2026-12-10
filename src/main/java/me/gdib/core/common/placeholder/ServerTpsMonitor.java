package me.gdib.core.common.placeholder;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import me.gdib.core.common.scheduler.SchedulerManager;

/** Measures actual server tick throughput without depending on fork-specific TPS APIs. */
public final class ServerTpsMonitor {
    private static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(60L);
    private final SchedulerManager scheduler;
    private final Deque<Long> tickTimes = new ArrayDeque<>();
    private int taskId = -1;

    public ServerTpsMonitor(SchedulerManager scheduler) {
        if (scheduler == null) throw new IllegalArgumentException("SchedulerManager cannot be null");
        this.scheduler = scheduler;
    }

    public synchronized void start() {
        if (taskId >= 0) return;
        tickTimes.clear();
        tickTimes.addLast(System.nanoTime());
        taskId = scheduler.runTimer(this::recordTick, 1L, 1L);
    }

    private synchronized void recordTick() {
        long now = System.nanoTime();
        tickTimes.addLast(now);
        while (tickTimes.size() > 2 && now - tickTimes.peekFirst() > WINDOW_NANOS) {
            tickTimes.removeFirst();
        }
    }

    /** Returns measured ticks per second over the available rolling window. */
    public synchronized double getTps() {
        if (tickTimes.size() < 2) return 20.0D;
        long first = tickTimes.peekFirst();
        long last = tickTimes.peekLast();
        long elapsed = last - first;
        if (elapsed <= 0L) return 20.0D;
        double tps = (tickTimes.size() - 1) * 1_000_000_000.0D / elapsed;
        return Math.max(0.0D, Math.min(20.0D, tps));
    }

    public synchronized String getFormattedTps() {
        return String.format(Locale.US, "%.2f", getTps());
    }

    public synchronized void stop() {
        if (taskId >= 0) {
            scheduler.cancelTask(taskId);
            taskId = -1;
        }
        tickTimes.clear();
    }
}
