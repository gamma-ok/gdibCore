package me.gdib.core.modules.chat.listener;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.chat.config.ChatConfig;
import me.gdib.core.modules.chat.service.ChatModerationService;
import me.gdib.core.modules.chat.service.ChatPresentationService;
import me.gdib.core.modules.chat.service.PrivateMessageService;

/** Chat, command moderation and connection-message event bridge. */
public final class ChatListener implements Listener {
	private final ModuleContext context;
	private final ChatConfig config;
	private final ChatModerationService moderation;
	private final ChatPresentationService presentation;
	private final PrivateMessageService privateMessages;

	public ChatListener(ModuleContext context, ChatConfig config, ChatModerationService moderation,
			ChatPresentationService presentation, PrivateMessageService privateMessages) {
		this.context = context;
		this.config = config;
		this.moderation = moderation;
		this.presentation = presentation;
		this.privateMessages = privateMessages;
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onChat(AsyncPlayerChatEvent event) {
		Player sender = event.getPlayer();
		String content = event.getMessage();
		if (moderation.checkChat(sender, content)) {
			event.setCancelled(true);
			return;
		}
		List<UUID> recipients = new ArrayList<>();
		for (Player recipient : event.getRecipients())
			recipients.add(recipient.getUniqueId());
		event.setCancelled(true);
		context.runSync(() -> {
			if (!sender.isOnline())
				return;
			Set<UUID> recipientSet = new HashSet<>(recipients);
			String safeContent = presentation.sanitizeContent(sender, content);
			String highlighted = presentation.highlightMentions(sender, safeContent, recipientSet);
			String formatted = presentation.formatChat(sender, highlighted);
			for (UUID id : recipients) {
				Player recipient = Bukkit.getPlayer(id);
				if (recipient != null)
					recipient.sendMessage(formatted);
			}
		});
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onCommand(PlayerCommandPreprocessEvent event) {
		if (moderation.checkCommand(event.getPlayer(), event.getMessage()))
			event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onJoin(PlayerJoinEvent event) {
		event.setJoinMessage(null);
		if (!config.enabled("join-quit", true) || !config.enabled("join-quit.join", true))
			return;
		String message = presentation.connectionMessage(event.getPlayer(), true);
		Bukkit.broadcastMessage(message);
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onQuit(PlayerQuitEvent event) {
		event.setQuitMessage(null);
		if (config.enabled("join-quit", true) && config.enabled("join-quit.quit", true))
			Bukkit.broadcastMessage(presentation.connectionMessage(event.getPlayer(), false));
		privateMessages.clearPlayer(event.getPlayer().getUniqueId());
		moderation.clearPlayer(event.getPlayer().getUniqueId());
	}
}
