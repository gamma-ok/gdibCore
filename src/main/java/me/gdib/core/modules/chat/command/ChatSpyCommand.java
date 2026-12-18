package me.gdib.core.modules.chat.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.chat.service.ChatSpyService;

public final class ChatSpyCommand implements CoreCommand {
	private final ChatSpyService service;
	private final MessageManager messages;

	public ChatSpyCommand(ChatSpyService service, MessageManager messages) {
		this.service = service;
		this.messages = messages;
	}

	public String getName() {
		return "chatspy";
	}

	public String getDescription() {
		return "Toggle moderation-block monitoring.";
	}

	public String getUsage() {
		return "/chatspy";
	}

	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage(messages.get("general.player-only"));
			return CommandResult.SUCCESS;
		}
		if (!sender.hasPermission(ChatSpyService.PERMISSION))
			return CommandResult.NO_PERMISSION;
		service.toggle((Player) sender);
		return CommandResult.SUCCESS;
	}
}
