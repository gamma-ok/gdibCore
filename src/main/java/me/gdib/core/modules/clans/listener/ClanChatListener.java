package me.gdib.core.modules.clans.listener;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.text.PlayerTextFormatService;
import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.model.ClanPermission;
import me.gdib.core.modules.clans.service.ClanService;

/**
 * Routes opted-in clan and allied-clan chat without touching Bukkit state
 * asynchronously.
 */
public final class ClanChatListener implements Listener {
	private enum Mode {
		CLAN, ALLY
	}

	private final ClanService clans;
	private final ClansConfig config;
	private final MessageManager messages;
	private final PlayerTextFormatService playerTextFormat;
	private final Map<UUID, Mode> modes = new ConcurrentHashMap<>();

	public ClanChatListener(ClanService clans, ClansConfig config, MessageManager messages, PlayerTextFormatService playerTextFormat) {
		this.clans = clans;
		this.config = config;
		this.messages = messages;
		this.playerTextFormat = playerTextFormat;
	}

	public boolean toggle(UUID playerId, boolean ally) {
		Mode requested = ally ? Mode.ALLY : Mode.CLAN;
		if (modes.get(playerId) == requested) {
			modes.remove(playerId);
			return false;
		}
		modes.put(playerId, requested);
		return true;
	}

	public void clear(UUID playerId) {
		modes.remove(playerId);
	}

	/** Disables ally chat immediately when a clan loses its final alliance. */
	public void onAlliesChanged(Clan clan) {
		if (clan == null || !clan.getAllies().isEmpty())
			return;
		for (UUID memberId : clan.getMembers().keySet()) {
			if (modes.remove(memberId) == Mode.ALLY) {
				Player online = Bukkit.getPlayer(memberId);
				if (online != null)
					messages.send(online, "clans.chat.auto-disabled", java.util.Collections.<String, String>emptyMap());
			}
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		clear(event.getPlayer().getUniqueId());
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onChat(AsyncPlayerChatEvent event) {
		UUID playerId = event.getPlayer().getUniqueId();
		Mode mode = modes.get(playerId);
		if (mode == null)
			return;
		event.setCancelled(true);
		String rawMessage = event.getMessage();
		Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
			Player sender = Bukkit.getPlayer(playerId);
			if (sender == null || !sender.isOnline())
				return;
			Clan clan = clans.getClanByMember(playerId).orElse(null);
			if (clan == null) {
				modes.remove(playerId);
				messages.send(sender, "clans.general.no-clan", java.util.Collections.<String, String>emptyMap());
				return;
			}
			if (!clans.canManage(playerId, ClanPermission.CHAT)) {
				modes.remove(playerId);
				messages.send(sender, "general.no-permission", java.util.Collections.<String, String>emptyMap());
				return;
			}
			if (mode == Mode.ALLY && clan.getAllies().isEmpty()) {
				modes.remove(playerId);
				messages.send(sender, "clans.chat.auto-disabled", java.util.Collections.<String, String>emptyMap());
				return;
			}
			String formatted;
			String safeMessage = playerTextFormat.formatInput(sender, rawMessage, "gdib.clan.chat.color");
			if (mode == Mode.CLAN) {
				formatted = messages.format(config.getClanChatFormat().replace("{player}", sender.getName())
						.replace("{message}", safeMessage));
				for (UUID memberId : clan.getMembers().keySet()) {
					Player recipient = Bukkit.getPlayer(memberId);
					if (recipient != null)
						recipient.sendMessage(formatted);
				}
			} else {
				formatted = config.getAllyChatFormat().replace("{clan}", clan.getName())
						.replace("{player}", sender.getName()).replace("{message}", safeMessage);
				formatted = messages.format(formatted);
				Set<UUID> recipients = new java.util.HashSet<>();
				recipients.addAll(clan.getMembers().keySet());
				for (UUID allyId : clan.getAllies())
					clans.getClan(allyId).ifPresent(ally -> recipients.addAll(ally.getMembers().keySet()));
				for (UUID recipientId : recipients) {
					Player recipient = Bukkit.getPlayer(recipientId);
					if (recipient != null)
						recipient.sendMessage(formatted);
				}
			}
		});
	}
}
