package me.gdib.core.modules.chat.service;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.PlayerTextFormatService;
import me.clip.placeholderapi.PlaceholderAPI;

/** Private-message routing, replies and in-memory ignore lists. */
public final class PrivateMessageService {
	private final FileConfiguration config;
	private final MessageManager messages;
	private final PlaceholderManager placeholders;
	private final PlayerTextFormatService playerTextFormat;
	private final Map<UUID, UUID> lastTarget = new HashMap<>();
	private final Map<UUID, Set<UUID>> ignored = new HashMap<>();
	private final boolean placeholderApiEnabled;

	public PrivateMessageService(FileConfiguration config, MessageManager messages, PlaceholderManager placeholders,
			PlayerTextFormatService playerTextFormat) {
		this.config = config;
		this.messages = messages;
		this.placeholders = placeholders;
		this.playerTextFormat = playerTextFormat;
		this.placeholderApiEnabled = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
	}

	public void send(Player sender, Player receiver, String content) {
		if (sender.equals(receiver)) {
			messages.send(sender, "chat.private-messages.cannot-message-self", Collections.<String, String>emptyMap());
			return;
		}
		if (isIgnoring(receiver, sender)) {
			messages.send(sender, "chat.private-messages.target-ignored", Collections.<String, String>emptyMap());
			return;
		}
		lastTarget.put(sender.getUniqueId(), receiver.getUniqueId());
		lastTarget.put(receiver.getUniqueId(), sender.getUniqueId());
		String safeContent = playerTextFormat.formatInput(sender, content, "gdib.chat.private.color");
		Map<String, String> to = new HashMap<>();
		to.put("receiver", receiver.getName());
		to.put("message", safeContent);
		Map<String, String> from = new HashMap<>();
		from.put("sender", sender.getName());
		from.put("message", safeContent);
		sender.sendMessage(resolve(receiver,
				config.getString("private-messages.sender.format", "&7(To <receiver>): <message>"), to));
		receiver.sendMessage(resolve(sender,
				config.getString("private-messages.receiver.format", "&7(From <sender>): <message>"), from));
		playSound(sender);
		playSound(receiver);
	}

	public Player getReplyTarget(Player player) {
		UUID id = lastTarget.get(player.getUniqueId());
		return id == null ? null : Bukkit.getPlayer(id);
	}

	public boolean isIgnoreEnabled() {
		return config.getBoolean("private-messages.ignore.enabled", true);
	}

	public boolean toggleIgnore(Player player, Player target) {
		Set<UUID> set = ignored.computeIfAbsent(player.getUniqueId(), key -> new HashSet<>());
		if (set.remove(target.getUniqueId())) {
			messages.send(player, "chat.private-messages.ignore.unignored", value(target));
			if (set.isEmpty())
				ignored.remove(player.getUniqueId());
			return false;
		}
		set.add(target.getUniqueId());
		messages.send(player, "chat.private-messages.ignore.ignored", value(target));
		return true;
	}

	public boolean isIgnoring(Player player, Player sender) {
		Set<UUID> set = ignored.get(player.getUniqueId());
		return set != null && set.contains(sender.getUniqueId());
	}

	public void clearPlayer(UUID id) {
		lastTarget.remove(id);
	}

	public void clear() {
		lastTarget.clear();
		ignored.clear();
	}

	private String resolve(Player placeholderPlayer, String format, Map<String, String> values) {
		String result = format;
		for (Map.Entry<String, String> entry : values.entrySet())
			result = result.replace("<" + entry.getKey() + ">", entry.getValue());
		result = placeholders.parseAngle(placeholderPlayer, result);
		if (placeholderApiEnabled) {
			try {
				result = PlaceholderAPI.setPlaceholders(placeholderPlayer, result);
			} catch (RuntimeException ignored) {
			}
		}
		result = result.replace("%luckperms_prefix%", "");
		return messages.format(result);
	}

	private void playSound(Player player) {
		if (!config.getBoolean("private-messages.sounds.enabled", true))
			return;
		String name = config.getString("private-messages.sounds.value", "NOTE_PLING");
		try {
			player.playSound(player.getLocation(), Sound.valueOf(name.toUpperCase(java.util.Locale.ROOT)), 1.0F, 1.0F);
		} catch (IllegalArgumentException exception) {
			player.playSound(player.getLocation(), Sound.NOTE_PLING, 1.0F, 1.0F);
		}
	}

	private Map<String, String> value(Player player) {
		Map<String, String> map = new HashMap<>();
		map.put("player", player.getName());
		return map;
	}
}
