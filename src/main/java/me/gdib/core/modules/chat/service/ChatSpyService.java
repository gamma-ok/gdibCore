package me.gdib.core.modules.chat.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;

/** Per-staff subscription to moderation blocks. */
public final class ChatSpyService {
	public static final String PERMISSION = "gdib.command.chatspy";
	private final Set<UUID> enabled = new HashSet<>();
	private final MessageManager messages;

	public ChatSpyService(MessageManager messages) {
		this.messages = messages;
	}

	public boolean toggle(Player player) {
		boolean state;
		if (enabled.remove(player.getUniqueId()))
			state = false;
		else {
			enabled.add(player.getUniqueId());
			state = true;
		}
		messages.send(player, state ? "chat.chatspy.enabled" : "chat.chatspy.disabled",
				java.util.Collections.<String, String>emptyMap());
		return state;
	}

	public void notifyBlocked(Player source, String module, String content) {
		Map<String, String> values = new HashMap<>();
		values.put("player", source.getName());
		values.put("module", module);
		values.put("content", ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', content)));
		String formatted = messages.get("chat.chatspy.format", values);
		for (Player staff : Bukkit.getOnlinePlayers()) {
			if (!staff.getUniqueId().equals(source.getUniqueId()) && enabled.contains(staff.getUniqueId())
					&& staff.hasPermission(PERMISSION))
				staff.sendMessage(formatted);
		}
	}

	public void clear() {
		enabled.clear();
	}
}
