package me.gdib.core.modules.staffmode.command;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.*;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.text.PlayerTextFormatService;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;
import me.gdib.core.modules.staffmode.service.StaffChatBridge;

public final class StaffChatCommand implements CoreCommand, StaffChatBridge {
	private final Set<UUID> toggled = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final MessageManager messages;
	private final ScoreboardContextService scoreboards;
	private final PlayerTextFormatService playerTextFormat;

	public StaffChatCommand(MessageManager messages) {
		this(messages, null, null);
	}

	public StaffChatCommand(MessageManager messages, ScoreboardContextService scoreboards, PlayerTextFormatService playerTextFormat) {
		this.messages = messages;
		this.scoreboards = scoreboards;
		this.playerTextFormat = playerTextFormat;
	}

	public String getName() {
		return "staffchat";
	}

	public String getDescription() {
		return "Toggle staff chat.";
	}

	public String getUsage() {
		return "/staffchat";
	}

	public CommandResult execute(CommandContext c) {
		CommandSender s = c.getSender();
		if (!(s instanceof Player)) {
			s.sendMessage("§cThis command can only be used in-game.");
			return CommandResult.SUCCESS;
		}
		Player p = (Player) s;
		boolean already = toggled.contains(p.getUniqueId());
		if (!already && !p.hasPermission("gdib.command.staffchat"))
			return CommandResult.NO_PERMISSION;
		boolean on = toggled.add(p.getUniqueId());
		if (!on)
			toggled.remove(p.getUniqueId());
		messages.send(p, on ? "staffchat.enabled" : "staffchat.disabled", Collections.<String, String>emptyMap());
		if (scoreboards != null)
			scoreboards.refresh(p);
		return CommandResult.SUCCESS;
	}

	public boolean isEnabled(Player p) {
		return toggled.contains(p.getUniqueId());
	}

	public void send(Player sender, String message) {
		Map<String, String> values = new HashMap<>();
		values.put("player", sender.getName());
		values.put("message", playerTextFormat == null ? message : playerTextFormat.formatInput(sender, message, "gdib.staffchat.color"));
		String f = messages.get("staffchat.format", values);
		for (Player p : Bukkit.getOnlinePlayers())
			if (p.hasPermission("gdib.command.staffchat"))
				p.sendMessage(f);
	}

	public void remove(UUID id) {
		toggled.remove(id);
	}

	public void clear() {
		toggled.clear();
	}
}
