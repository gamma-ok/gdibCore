package me.gdib.core.common.message;

import java.util.Map;
import java.util.Objects;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import me.gdib.core.common.config.ConfigManager;

/** Centralized message formatting and lookup for all gdibCore modules. */
public final class MessageManager {

	private final ConfigManager configManager;
	private FileConfiguration messages;

	public MessageManager(ConfigManager configManager) {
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
					result = result.replace("<" + entry.getKey() + ">",
							entry.getValue() == null ? "" : entry.getValue());
				}
			}
		}
		return format(result);
	}


	/**
	 * Counts consecutively configured numbered message pages (for example,
	 * help-1, help-2 or page-1, page-2) below a message section.
	 */
	public int getSequentialPageCount(String sectionPath, String keyPrefix) {
		Objects.requireNonNull(sectionPath, "Message section cannot be null");
		Objects.requireNonNull(keyPrefix, "Page key prefix cannot be null");
		if (messages == null) return 0;
		org.bukkit.configuration.ConfigurationSection section = messages.getConfigurationSection(sectionPath);
		if (section == null) return 0;
		java.util.Set<String> keys = section.getKeys(false);
		int count = 0;
		while (keys.contains(keyPrefix + (count + 1))) count++;
		return count;
	}

	public String get(String path) {
		Objects.requireNonNull(path, "Message path cannot be null");
		String value = messages == null ? null : messages.getString(path);
		return format(value == null ? "&cMissing message: " + path
				: value.replace("%prefix%", messages.getString("general.prefix", "&b&lGD&f&lIB &8»")));
	}

	public String get(String path, Map<String, String> placeholders) {
		return format(get(path), placeholders);
	}

	/**
	 * Returns a configured message list with color codes and prefix expansion
	 * applied.
	 */
	public java.util.List<String> getList(String path) {
		Objects.requireNonNull(path, "Message path cannot be null");
		java.util.List<String> values = messages == null ? null : messages.getStringList(path);
		java.util.List<String> formatted = new java.util.ArrayList<>();
		if (values == null || values.isEmpty()) {
			formatted.add(format("&cMissing message list: " + path));
			return java.util.Collections.unmodifiableList(formatted);
		}
		String prefix = messages.getString("general.prefix", "&b&lGD&f&lIB &8»");
		for (String value : values)
			formatted.add(format(value.replace("%prefix%", prefix)));
		return java.util.Collections.unmodifiableList(formatted);
	}

	public void send(Player player, String message) {
		ensureMainThread();
		Objects.requireNonNull(player, "Player cannot be null");
		player.sendMessage(
				format(message.replace("%prefix%", messages.getString("general.prefix", "&b&lGD&f&lIB &8»"))));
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
		return format(messages == null ? "&b&lGD&f&lIB &8»" : messages.getString("general.prefix", "&b&lGD&f&lIB &8»"));
	}

	public void broadcast(String message) {
		ensureMainThread();
		Bukkit.broadcastMessage(
				format(message.replace("%prefix%", messages.getString("general.prefix", "&b&lGD&f&lIB &8»"))));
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
