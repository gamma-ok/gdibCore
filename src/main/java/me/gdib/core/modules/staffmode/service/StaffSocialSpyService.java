package me.gdib.core.modules.staffmode.service;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;
import java.util.HashMap;

public final class StaffSocialSpyService {
	private final Set<UUID> enabled = new HashSet<>();
	private final MessageManager messages;
	private final ScoreboardContextService scoreboards;

	public StaffSocialSpyService(MessageManager messages) {
		this(messages, null);
	}

	public StaffSocialSpyService(MessageManager messages, ScoreboardContextService scoreboards) {
		this.messages = messages;
		this.scoreboards = scoreboards;
	}

	public boolean isEnabled(Player p) {
		return p != null && enabled.contains(p.getUniqueId());
	}

	public void setEnabled(Player p, boolean state, boolean notify) {
		if (p == null)
			return;
		boolean changed = state ? enabled.add(p.getUniqueId()) : enabled.remove(p.getUniqueId());
		if (notify)
			messages.send(p, state ? "socialspy.enabled" : "socialspy.disabled",
					Collections.<String, String>emptyMap());
		if (changed && scoreboards != null)
			scoreboards.refresh(p);
	}

	public void relay(Player sender, String target, String message) {
		Map<String, String> values = new HashMap<>();
		values.put("player", sender.getName());
		values.put("target", target);
		values.put("message", message);
		String formatted = messages.get("socialspy.format", values);
		for (Player staff : Bukkit.getOnlinePlayers())
			if (isEnabled(staff) && staff.hasPermission("gdib.staffmode.socialspy") && !staff.equals(sender)
					&& !staff.getName().equalsIgnoreCase(target))
				staff.sendMessage(formatted);
	}

	public void clear() {
		enabled.clear();
	}
}
