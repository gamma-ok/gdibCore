package me.gdib.core.modules.chat.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.chat.config.ChatConfig;

/** Immutable-config chat/command rate limiting and advertising detection. */
public final class ChatModerationService {
	private static final Pattern IPV4 = Pattern
			.compile("(?i)(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?(?![\\w.])");
	private static final Pattern DOMAIN = Pattern
			.compile("(?i)(?:https?://)?(?:www\\.)?([a-z0-9-]+(?:\\.[a-z0-9-]+)+)(?::\\d+)?(?:/[^\\s]*)?");
	private static final java.util.Set<String> TEXT_COMMANDS = new java.util.HashSet<>(
			java.util.Arrays.asList("msg", "tell", "w", "whisper", "reply", "r", "broadcast", "helpop", "me"));

	private final ModuleContext context;
	private final MessageManager messages;
	private final ChatSpyService spy;
	private final boolean chatSpamEnabled, repeatChat, commandSpamEnabled, repeatCommands;
	private final long chatDelay, commandDelay;
	private final List<String> commandWhitelist;
	private final boolean chatAdvertisingEnabled, chatBlockIps, chatBlockUrls;
	private final List<String> chatWhitelist;
	private final boolean commandAdvertisingEnabled, commandBlockIps, commandBlockUrls;
	private final List<String> commandAdWhitelist;
	private final boolean executePunishment;
	private final String punishmentCommand;
	private final Map<UUID, Long> lastChat = new ConcurrentHashMap<>(), lastCommand = new ConcurrentHashMap<>();
	private final Map<UUID, String> previousChat = new ConcurrentHashMap<>(),
			previousCommand = new ConcurrentHashMap<>();

	public ChatModerationService(ModuleContext context, ChatConfig config, MessageManager messages,
			ChatSpyService spy) {
		this.context = context;
		this.messages = messages;
		this.spy = spy;
		FileConfiguration source = config.source();
		chatSpamEnabled = source.getBoolean("anti-spam.chat.enabled", true);
		chatDelay = Math.max(0L, source.getLong("anti-spam.chat.delay", 2L));
		repeatChat = source.getBoolean("anti-spam.chat.block-repetitive-messages", true);
		commandSpamEnabled = source.getBoolean("anti-spam.commands.enabled", true);
		commandDelay = Math.max(0L, source.getLong("anti-spam.commands.delay", 2L));
		repeatCommands = source.getBoolean("anti-spam.commands.block-repetitive-commands", true);
		commandWhitelist = immutable(source.getStringList("anti-spam.commands.whitelist"));
		chatAdvertisingEnabled = source.getBoolean("anti-advertising.chat.enabled", true);
		chatBlockIps = source.getBoolean("anti-advertising.chat.block-ips", true);
		chatBlockUrls = source.getBoolean("anti-advertising.chat.block-urls", true);
		chatWhitelist = immutable(source.getStringList("anti-advertising.chat.whitelist-domains"));
		commandAdvertisingEnabled = source.getBoolean("anti-advertising.commands.enabled", true);
		commandBlockIps = source.getBoolean("anti-advertising.commands.block-ips", true);
		commandBlockUrls = source.getBoolean("anti-advertising.commands.block-urls", true);
		commandAdWhitelist = immutable(source.getStringList("anti-advertising.commands.whitelist-domains"));
		executePunishment = source.getBoolean("anti-advertising.punishment.execute-command", false);
		punishmentCommand = source.getString("anti-advertising.punishment.command", "");
	}

	private static List<String> immutable(List<String> values) {
		return Collections.unmodifiableList(new ArrayList<>(values));
	}

	/**
	 * Safe to call from AsyncPlayerChatEvent: only immutable settings and
	 * concurrent state are accessed.
	 */
	public boolean checkChat(Player player, String content) {
		UUID id = player.getUniqueId();
		if (chatSpamEnabled) {
			if (isDelayed(lastChat, id, chatDelay)) {
				block(player, "anti-spam", content, "chat.anti-spam.chat-delay",
						remainingSeconds(lastChat, id, chatDelay));
				return true;
			}
			if (repeatChat && content.equals(previousChat.put(id, content))) {
				block(player, "anti-spam", content, "chat.anti-spam.repetitive-message", 0L);
				return true;
			}
			lastChat.put(id, System.currentTimeMillis());
		}
		if (chatAdvertisingEnabled && containsAdvertising(content, chatBlockIps, chatBlockUrls, chatWhitelist)) {
			block(player, "anti-advertising", content, "chat.anti-advertising.blocked-chat", 0L);
			punish(player);
			return true;
		}
		previousChat.put(id, content);
		return false;
	}

	/** Must be called on the primary thread from PlayerCommandPreprocessEvent. */
	public boolean checkCommand(Player player, String rawCommand) {
		String command = rawCommand.startsWith("/") ? rawCommand.substring(1) : rawCommand;
		String label = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
		boolean spamExempt = commandWhitelist.stream().anyMatch(value -> value.equalsIgnoreCase(label));
		UUID id = player.getUniqueId();
		if (!spamExempt && commandSpamEnabled) {
			if (isDelayed(lastCommand, id, commandDelay)) {
				block(player, "anti-spam", rawCommand, "chat.anti-spam.command-delay",
						remainingSeconds(lastCommand, id, commandDelay));
				return true;
			}
			if (repeatCommands && command.equalsIgnoreCase(previousCommand.put(id, command))) {
				block(player, "anti-spam", rawCommand, "chat.anti-spam.repetitive-command", 0L);
				return true;
			}
			lastCommand.put(id, System.currentTimeMillis());
		}
		String[] commandParts = command.split("\\s+", 2);
		String commandContent = commandParts.length > 1 ? commandParts[1] : "";
		if (commandAdvertisingEnabled && TEXT_COMMANDS.contains(label)
				&& containsAdvertising(commandContent, commandBlockIps, commandBlockUrls, commandAdWhitelist)) {
			block(player, "anti-advertising", rawCommand, "chat.anti-advertising.blocked-command", 0L);
			punish(player);
			return true;
		}
		previousCommand.put(id, command);
		return false;
	}

	private boolean isDelayed(Map<UUID, Long> timestamps, UUID id, long delaySeconds) {
		if (delaySeconds <= 0L)
			return false;
		Long previous = timestamps.get(id);
		return previous != null && System.currentTimeMillis() - previous < delaySeconds * 1000L;
	}

	private long remainingSeconds(Map<UUID, Long> timestamps, UUID id, long delaySeconds) {
		Long previous = timestamps.get(id);
		if (previous == null)
			return delaySeconds;
		long remainingMillis = delaySeconds * 1000L - (System.currentTimeMillis() - previous);
		return Math.max(1L, (remainingMillis + 999L) / 1000L);
	}

	private boolean containsAdvertising(String text, boolean blockIps, boolean blockUrls, List<String> whitelist) {
		if (blockIps && IPV4.matcher(text).find())
			return true;
		if (!blockUrls)
			return false;
		Matcher matcher = DOMAIN.matcher(text);
		while (matcher.find()) {
			String host = matcher.group(1).toLowerCase(Locale.ROOT);
			boolean allowed = false;
			for (String domain : whitelist) {
				String normalized = domain.toLowerCase(Locale.ROOT).trim();
				if (normalized.startsWith("www."))
					normalized = normalized.substring(4);
				if (host.equals(normalized) || host.endsWith("." + normalized)) {
					allowed = true;
					break;
				}
			}
			if (!allowed)
				return true;
		}
		return false;
	}

	private void block(Player player, String module, String content, String messagePath, long delay) {
		Map<String, String> values = new java.util.HashMap<>();
		values.put("seconds", Long.toString(delay));
		context.runSync(() -> {
			if (player.isOnline())
				messages.send(player, messagePath, values);
			spy.notifyBlocked(player, module, content);
		});
	}

	private void punish(Player player) {
		if (!executePunishment || punishmentCommand == null || punishmentCommand.trim().isEmpty())
			return;
		context.runSync(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
				punishmentCommand.replace("<player>", player.getName())));
	}

	public void clearPlayer(UUID id) {
		lastChat.remove(id);
		lastCommand.remove(id);
		previousChat.remove(id);
		previousCommand.remove(id);
	}

	public void clear() {
		lastChat.clear();
		lastCommand.clear();
		previousChat.clear();
		previousCommand.clear();
	}
}
