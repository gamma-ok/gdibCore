package me.gdib.core.modules.chat.command;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.chat.service.PrivateMessageService;

public final class ReplyCommand implements CoreCommand {
	private final PrivateMessageService service;
	private final MessageManager messages;

	public ReplyCommand(PrivateMessageService service, MessageManager messages) {
		this.service = service;
		this.messages = messages;
	}

	public String getName() {
		return "reply";
	}

	public String getDescription() {
		return "Reply to the last private message.";
	}

	public String getUsage() {
		return "/reply <message>";
	}

	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage(messages.get("general.player-only"));
			return CommandResult.SUCCESS;
		}
		if (!sender.hasPermission("gdib.command.reply"))
			return CommandResult.NO_PERMISSION;
		if (context.getArgumentCount() < 1)
			return CommandResult.USAGE_ERROR;
		Player target = service.getReplyTarget((Player) sender);
		if (target == null) {
			messages.send((Player) sender, "chat.private-messages.no-reply-target",
					java.util.Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		service.send((Player) sender, target, MessageCommand.join(context.getArguments(), 0));
		return CommandResult.SUCCESS;
	}
}
