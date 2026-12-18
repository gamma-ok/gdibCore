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

public final class IgnoreCommand implements CoreCommand {
	private final PrivateMessageService service;
	private final MessageManager messages;

	public IgnoreCommand(PrivateMessageService service, MessageManager messages) {
		this.service = service;
		this.messages = messages;
	}

	public String getName() {
		return "ignore";
	}

	public String getDescription() {
		return "Toggle private-message ignoring for a player.";
	}

	public String getUsage() {
		return "/ignore <player>";
	}

	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage(messages.get("general.player-only"));
			return CommandResult.SUCCESS;
		}
		if (!sender.hasPermission("gdib.command.ignore"))
			return CommandResult.NO_PERMISSION;
		if (!service.isIgnoreEnabled())
			return CommandResult.SUCCESS;
		if (!context.hasArgument(0))
			return CommandResult.USAGE_ERROR;
		Player target = Bukkit.getPlayerExact(context.getArgument(0));
		if (target == null) {
			sender.sendMessage(messages.get("general.player-not-found",
					java.util.Collections.singletonMap("player", context.getArgument(0))));
			return CommandResult.SUCCESS;
		}
		if (target.equals(sender)) {
			messages.send((Player) sender, "chat.private-messages.cannot-message-self",
					java.util.Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}
		service.toggleIgnore((Player) sender, target);
		return CommandResult.SUCCESS;
	}

	public List<String> tabComplete(CommandContext context) {
		List<String> result = new ArrayList<>();
		if (context.getArgumentCount() == 1)
			for (Player p : Bukkit.getOnlinePlayers())
				result.add(p.getName());
		return result;
	}
}
