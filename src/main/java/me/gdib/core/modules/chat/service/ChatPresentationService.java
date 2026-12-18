package me.gdib.core.modules.chat.service;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import me.clip.placeholderapi.PlaceholderAPI;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.PlayerTextFormatService;
import me.gdib.core.modules.chat.config.ChatConfig;
import me.gdib.core.modules.clans.service.ClanService;

/** Resolves chat formats, connection messages and mention highlighting. */
public final class ChatPresentationService {
	private final ChatConfig config;
	private final MessageManager messages;
	private final PlaceholderManager placeholders;
	private final ClanService clans;
	private final PlayerTextFormatService playerTextFormat;
	private final boolean placeholderApiEnabled;

	public ChatPresentationService(ChatConfig config, MessageManager messages, PlaceholderManager placeholders,
			ClanService clans, PlayerTextFormatService playerTextFormat) {
		this.config = config;
		this.messages = messages;
		this.placeholders = placeholders;
		this.clans = clans;
		this.playerTextFormat = playerTextFormat;
		this.placeholderApiEnabled = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
	}

	public String sanitizeContent(Player sender, String content) {
		return playerTextFormat.formatInput(sender, content, "gdib.chat.color");
	}

	public String formatChat(Player player, String message) {
		FileConfiguration c = config.source();
		if (!c.getBoolean("formats.enabled", true))
			return messages.format(player.getDisplayName() + ": " + message);
		String path = "formats.default." + (hasClan(player) ? "clan" : "no-clan");
		String format = c.getString(path, "<player>: <message>");
		ConfigurationSection custom = c.getConfigurationSection("formats.custom");
		if (custom != null) {
			for (String key : custom.getKeys(false)) {
				ConfigurationSection entry = custom.getConfigurationSection(key);
				if (entry == null)
					continue;
				String permission = entry.getString("permission", "");
				if (!permission.isEmpty() && player.hasPermission(permission)) {
					format = entry.getString(hasClan(player) ? "clan" : "no-clan", format);
					break;
				}
			}
		}
		Map<String, String> values = new HashMap<>();
		values.put("player", player.getName());
		values.put("message", message);
		return resolve(player, format, values);
	}

	public String connectionMessage(Player player, boolean join) {
		String root = join ? "join-quit.join" : "join-quit.quit";
		FileConfiguration c = config.source();
		String format = c.getString(root + ".default", "<player>");
		ConfigurationSection custom = c.getConfigurationSection(root + ".custom-formats");
		if (custom != null) {
			for (String key : custom.getKeys(false)) {
				ConfigurationSection entry = custom.getConfigurationSection(key);
				if (entry == null)
					continue;
				String permission = entry.getString("permission", "");
				if (!permission.isEmpty() && player.hasPermission(permission)) {
					format = entry.getString("format", format);
					break;
				}
			}
		}
		Map<String, String> values = new HashMap<>();
		values.put("player", player.getName());
		return resolve(player, format, values);
	}

	public String highlightMentions(Player sender, String message, Set<UUID> recipients) {
		if (!config.enabled("mentions", true) || !sender.hasPermission("gdib.chat.mention"))
			return message;
		String symbol = config.string("mentions.symbol", "@");
		String color = config.string("mentions.highlight-color", "&e");
		String result = message;
		for (Player target : Bukkit.getOnlinePlayers()) {
			if (target.equals(sender) || !recipients.contains(target.getUniqueId()))
				continue;
			String token = symbol + target.getName();
			java.util.regex.Pattern pattern = java.util.regex.Pattern
					.compile("(?i)(?<![A-Za-z0-9_])" + java.util.regex.Pattern.quote(token) + "(?![A-Za-z0-9_])");
			java.util.regex.Matcher matcher = pattern.matcher(result);
			if (matcher.find()) {
				result = matcher.replaceAll(java.util.regex.Matcher.quoteReplacement(color + token + "&r"));
				if (config.enabled("mentions.sound", false))
					playMentionSound(target);
			}
		}
		return result;
	}

	private void playMentionSound(Player target) {
		String soundName = config.string("mentions.sound.value", "NOTE_PLING");
		try {
			target.playSound(target.getLocation(), Sound.valueOf(soundName.toUpperCase(Locale.ROOT)), 1.0F, 1.0F);
		} catch (IllegalArgumentException exception) {
			target.playSound(target.getLocation(), Sound.NOTE_PLING, 1.0F, 1.0F);
		}
	}

	private boolean hasClan(Player player) {
		return clans != null && clans.isReady() && clans.getClanByMember(player.getUniqueId()).isPresent();
	}

	private String resolve(Player player, String format, Map<String, String> values) {
		String result = format;
		for (Map.Entry<String, String> entry : values.entrySet())
			result = result.replace("<" + entry.getKey() + ">", entry.getValue());
		result = placeholders.parseAngle(player, result);
		result = result.replaceAll("<gdib_[a-zA-Z0-9_.-]+>", "");
		if (placeholderApiEnabled) {
			try {
				result = PlaceholderAPI.setPlaceholders(player, result);
			} catch (RuntimeException ignored) {
			}
		}
		result = result.replace("%luckperms_prefix%", "");
		return messages.format(result);
	}
}
