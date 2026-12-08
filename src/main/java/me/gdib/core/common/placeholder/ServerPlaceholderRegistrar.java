package me.gdib.core.common.placeholder;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Registers lightweight server and viewer placeholders shared by TAB and Scoreboard. */
public final class ServerPlaceholderRegistrar {
    private final PlaceholderManager placeholders;
    private final long startedAtMillis;
    private final DateTimeFormatter dateFormatter;
    private final ZoneId serverZone;
    private final Logger logger;
    private final ServerTpsMonitor tpsMonitor;
    private boolean registered;

    public ServerPlaceholderRegistrar(JavaPlugin plugin, PlaceholderManager placeholders, String datePattern, ServerTpsMonitor tpsMonitor) {
        Objects.requireNonNull(plugin, "Plugin cannot be null");
        this.placeholders = Objects.requireNonNull(placeholders, "PlaceholderManager cannot be null");
        this.tpsMonitor = Objects.requireNonNull(tpsMonitor, "TPS monitor cannot be null");
        this.logger = plugin.getLogger();
        this.startedAtMillis = ManagementStart.START_TIME;
        this.serverZone = ZoneId.systemDefault();

        String configuredPattern = datePattern == null || datePattern.trim().isEmpty()
                ? "dd MMM yyyy hh:mma" : datePattern.trim();
        DateTimeFormatter formatter;
        try {
            formatter = DateTimeFormatter.ofPattern(configuredPattern, Locale.ENGLISH).withZone(serverZone);
        } catch (IllegalArgumentException exception) {
            logger.warning("Invalid settings.date-format '" + configuredPattern
                    + "'. Using default format 'dd MMM yyyy hh:mma'.");
            formatter = DateTimeFormatter.ofPattern("dd MMM yyyy hh:mma", Locale.ENGLISH).withZone(serverZone);
        }
        this.dateFormatter = formatter;
    }

    public void register() {
        if (registered) return;
        register("server_date", player -> dateFormatter.format(Instant.now()).replace("AM", "am").replace("PM", "pm"));
        register("server_tps", player -> formatTps());
        register("memory-used", player -> Long.toString((Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576L));
        register("memory-max", player -> Long.toString(Runtime.getRuntime().maxMemory() / 1048576L));
        register("server_uptime", player -> formatDuration(System.currentTimeMillis() - startedAtMillis));
        register("server_version", player -> Bukkit.getBukkitVersion());
        register("online", player -> Integer.toString(Bukkit.getOnlinePlayers().size()));
        register("ping", ServerPlaceholderRegistrar::getPing);
        registered = true;
    }

    public void unregister() {
        if (!registered) return;
        for (String key : new String[] {"server_date", "server_tps", "memory-used", "memory-max", "server_uptime", "server_version", "online", "ping"})
            placeholders.unregister(key);
        registered = false;
    }

    private void register(String key, java.util.function.Function<Player, String> provider) {
        if (!placeholders.isRegistered(key)) placeholders.register(key, provider);
    }

    private String formatTps() {
        return tpsMonitor.getFormattedTps();
    }

    private static String getPing(Player player) {
        if (player == null) return "0";
        try {
            Method getHandle = player.getClass().getMethod("getHandle");
            Object handle = getHandle.invoke(player);
            java.lang.reflect.Field ping = handle.getClass().getField("ping");
            return Integer.toString(ping.getInt(handle));
        } catch (ReflectiveOperationException ignored) {
            try {
                Method method = player.getClass().getMethod("getPing");
                return String.valueOf(method.invoke(player));
            } catch (ReflectiveOperationException ignoredAgain) { return "0"; }
        }
    }

    private static String formatDuration(long millis) {
        long seconds = Math.max(0L, millis / 1000L);
        long days = TimeUnit.SECONDS.toDays(seconds); seconds -= TimeUnit.DAYS.toSeconds(days);
        long hours = TimeUnit.SECONDS.toHours(seconds); seconds -= TimeUnit.HOURS.toSeconds(hours);
        long minutes = TimeUnit.SECONDS.toMinutes(seconds); seconds -= TimeUnit.MINUTES.toSeconds(minutes);
        if (days > 0) return days + "d " + hours + "h " + minutes + "m";
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes + "m " + seconds + "s";
    }

    private static final class ManagementStart {
        private static final long START_TIME = System.currentTimeMillis();
    }
}
