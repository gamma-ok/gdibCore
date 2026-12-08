package me.gdib.core.common.message;

import java.util.Map;
import java.util.Objects;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.config.CoreConfig;

/** Centralized message formatting and lookup for all gdibCore modules. */
public final class MessageManager {

    private final CoreConfig coreConfig;
    private final ConfigManager configManager;
    private FileConfiguration messages;

    public MessageManager(CoreConfig coreConfig, ConfigManager configManager) {
        this.coreConfig = Objects.requireNonNull(coreConfig, "CoreConfig cannot be null");
        this.configManager = Objects.requireNonNull(configManager, "ConfigManager cannot be null");
        this.messages = configManager.loadConfig("messages.yml");
    }

    public String format(String message) {
        Objects.requireNonNull(message, "Message cannot be null");
        return ChatColor.translateAlternateColorCodes('&', message);
    }

    public String format(String message, Map<String, String> placeholders) {
        String result = Objects.requireNonNull(message, "Message cannot be null");
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                if (entry.getKey() != null) {
                    result = result.replace("<" + entry.getKey() + ">", entry.getValue() == null ? "" : entry.getValue());
                }
            }
        }
        return format(result);
    }

    public String get(String path) {
        Objects.requireNonNull(path, "Message path cannot be null");
        String value = messages == null ? null : messages.getString(path);
        return value == null ? "&cMissing message: " + path : value;
    }

    public String get(String path, Map<String, String> placeholders) {
        return format(get(path), placeholders);
    }

    public void send(Player player, String message) {
        ensureMainThread();
        Objects.requireNonNull(player, "Player cannot be null");
        player.sendMessage(format(message));
    }

    public void send(Player player, String path, Map<String, String> placeholders) {
        ensureMainThread();
        Objects.requireNonNull(player, "Player cannot be null");
        player.sendMessage(get(path, placeholders));
    }

    public void sendPrefixed(Player player, String message) {
        ensureMainThread();
        Objects.requireNonNull(player, "Player cannot be null");
        player.sendMessage(getPrefix() + " " + format(message));
    }

    public String getPrefix() {
        return format(coreConfig.getPrefix());
    }

    public void broadcast(String message) {
        ensureMainThread();
        Bukkit.broadcastMessage(format(message));
    }

    public void broadcastPrefixed(String message) {
        ensureMainThread();
        Bukkit.broadcastMessage(getPrefix() + " " + format(message));
    }

    public void reload() {
        configManager.reloadConfig("messages.yml");
        messages = configManager.getConfig("messages.yml");
    }

    private void ensureMainThread() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("MessageManager operations must be executed on the main server thread.");
        }
    }
}
