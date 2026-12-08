package me.gdib.core.common.placeholder;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Measures actual server tick throughput without depending on fork-specific TPS APIs. */
public final class ServerTpsMonitor {
    private static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(60L);
    private final JavaPlugin plugin;
    private final Deque<Long> tickTimes = new ArrayDeque<>();
    private BukkitTask task;

    public ServerTpsMonitor(JavaPlugin plugin) {
        if (plugin == null) throw new IllegalArgumentException("Plugin cannot be null");
        this.plugin = plugin;
    }

    public synchronized void start() {
        if (task != null) return;
        tickTimes.clear();
        tickTimes.addLast(System.nanoTime());
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::recordTick, 1L, 1L);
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
        if (task != null) {
            task.cancel();
            task = null;
        }
        tickTimes.clear();
    }
}
