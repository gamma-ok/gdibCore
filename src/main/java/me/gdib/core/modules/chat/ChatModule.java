package me.gdib.core.modules.chat;

import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.configuration.file.FileConfiguration;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.PlayerTextFormatService;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.chat.command.ChatSpyCommand;
import me.gdib.core.modules.chat.command.IgnoreCommand;
import me.gdib.core.modules.chat.command.MessageCommand;
import me.gdib.core.modules.chat.command.ReplyCommand;
import me.gdib.core.modules.chat.config.ChatConfig;
import me.gdib.core.modules.chat.listener.ChatListener;
import me.gdib.core.modules.chat.service.ChatModerationService;
import me.gdib.core.modules.chat.service.ChatPresentationService;
import me.gdib.core.modules.chat.service.ChatSpyService;
import me.gdib.core.modules.chat.service.PrivateMessageService;
import me.gdib.core.modules.clans.service.ClanService;

/** Player chat, private messages, mentions and automated chat moderation. */
public final class ChatModule extends AbstractModule {
	private ChatConfig configuration;
	private ChatSpyService chatSpy;
	private ChatModerationService moderation;
	private PrivateMessageService privateMessages;
	private ChatListener listener;

	public ChatModule() {
		super(new ModuleDescriptor("chat", "Player communication and chat moderation.",
				java.util.Collections.emptyList(), true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		FileConfiguration source = context.getModuleConfig().getConfig();
		configuration = new ChatConfig(source);
		MessageManager messages = context.getService(MessageManager.class);
		PlaceholderManager placeholders = context.getService(PlaceholderManager.class);
		chatSpy = new ChatSpyService(messages);
		moderation = new ChatModerationService(context, configuration, messages, chatSpy);
		privateMessages = new PrivateMessageService(source, messages, placeholders,
				context.getService(PlayerTextFormatService.class));
		ChatPresentationService presentation = new ChatPresentationService(configuration, messages, placeholders,
				context.getOptionalService(ClanService.class).orElse(null),
				context.getService(PlayerTextFormatService.class));

		listener = new ChatListener(context, configuration, moderation, presentation, privateMessages);
		Bukkit.getPluginManager().registerEvents(listener, context.getPlugin());

		if (source.getBoolean("private-messages.enabled", true)) {
			context.registerCommand(new MessageCommand(privateMessages, messages));
			context.registerCommand(new ReplyCommand(privateMessages, messages));
			if (source.getBoolean("private-messages.ignore.enabled", true))
				context.registerCommand(new IgnoreCommand(privateMessages, messages));
		}
		context.registerCommand(new ChatSpyCommand(chatSpy, messages));

		context.registerService(ChatSpyService.class, chatSpy);
		context.registerService(PrivateMessageService.class, privateMessages);
		context.getPlugin().getLogger().info("[Chat] Initialized chat, private messages and moderation.");
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (listener != null) {
			HandlerList.unregisterAll(listener);
			listener = null;
		}
		if (chatSpy != null)
			chatSpy.clear();
		if (moderation != null)
			moderation.clear();
		if (privateMessages != null)
			privateMessages.clear();
		context.unregisterService(ChatSpyService.class);
		context.unregisterService(PrivateMessageService.class);
		if (context.getModuleConfig() != null) {
			try {
				context.getModuleConfig().unload();
			} catch (RuntimeException exception) {
				context.getPlugin().getLogger()
						.warning("[Chat] Could not unload config.yml: " + exception.getMessage());
			}
		}
		chatSpy = null;
		moderation = null;
		privateMessages = null;
		configuration = null;
	}
}
