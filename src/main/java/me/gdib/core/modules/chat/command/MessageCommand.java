package me.gdib.core.modules.chat.command;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.chat.service.PrivateMessageService;

public final class MessageCommand implements CoreCommand {
	private final PrivateMessageService service;
	private final MessageManager messages;

	public MessageCommand(PrivateMessageService service, MessageManager messages) {
		this.service = service;
		this.messages = messages;
	}

	public String getName() {
		return "msg";
	}

	public String getDescription() {
		return "Send a private message.";
	}

	public String getUsage() {
		return "/msg <player> <message>";
	}

	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage(messages.get("general.player-only"));
			return CommandResult.SUCCESS;
		}
		if (!sender.hasPermission("gdib.command.msg"))
			return CommandResult.NO_PERMISSION;
		if (context.getArgumentCount() < 2)
			return CommandResult.USAGE_ERROR;
		Player target = Bukkit.getPlayerExact(context.getArgument(0));
		if (target == null) {
			sender.sendMessage(messages.get("general.player-not-found",
					java.util.Collections.singletonMap("player", context.getArgument(0))));
			return CommandResult.SUCCESS;
		}
		String content = join(context.getArguments(), 1);
		if (content.trim().isEmpty())
			return CommandResult.USAGE_ERROR;
		service.send((Player) sender, target, content);
		return CommandResult.SUCCESS;
	}

	public List<String> tabComplete(CommandContext context) {
		List<String> result = new ArrayList<>();
		if (context.getArgumentCount() == 1)
			for (Player player : Bukkit.getOnlinePlayers())
				result.add(player.getName());
		return result;
	}

	static String join(String[] args, int start) {
		StringBuilder value = new StringBuilder();
		for (int i = start; i < args.length; i++) {
			if (i > start)
				value.append(' ');
			value.append(args[i]);
		}
		return value.toString();
	}
}
