package me.gdib.core.modules.worlds.command;

import java.util.Collections;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.worlds.service.WorldsService;

/** Toggles BuildMode for the sender or an online target. */
public final class BuildModeCommand implements CoreCommand {

	private final WorldsService worlds;
	private final MessageManager messages;

	public BuildModeCommand(WorldsService worlds, MessageManager messages) {
		this.worlds = worlds;
		this.messages = messages;
	}

	@Override
	public String getName() {
		return "buildmode";
	}

	@Override
	public String getDescription() {
		return "Toggle BuildMode for yourself or another player.";
	}

	@Override
	public String getUsage() {
		return "§cUsage: /buildmode [player]";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		int count = context.getArgumentCount();

		if (count > 1)
			return CommandResult.USAGE_ERROR;

		if (count == 0) {
			if (!(sender instanceof Player)) {
				sender.sendMessage(messages.get("general.player-only"));
				return CommandResult.SUCCESS;
			}
			if (!sender.hasPermission(WorldsService.BUILD_PERMISSION)) {
				sender.sendMessage(messages.get("general.no-permission"));
				return CommandResult.SUCCESS;
			}

			Player player = (Player) sender;
			boolean enabled = !worlds.isBuildMode(player);
			worlds.setBuildMode(player, enabled);
			messages.send(player, enabled ? "buildmode.enabled" : "buildmode.disabled",
					Collections.<String, String>emptyMap());
			return CommandResult.SUCCESS;
		}

		if (!sender.hasPermission(WorldsService.BUILD_OTHERS_PERMISSION)) {
			sender.sendMessage(messages.get("general.no-permission"));
			return CommandResult.SUCCESS;
		}

		Player target = Bukkit.getPlayerExact(context.getArgument(0));
		if (target == null) {
			sender.sendMessage(messages.get("general.player-not-found",
					Collections.singletonMap("player", context.getArgument(0))));
			return CommandResult.SUCCESS;
		}

		boolean enabled = !worlds.isBuildMode(target);
		worlds.setBuildMode(target, enabled);

		String path = enabled ? "buildmode.enabled-other" : "buildmode.disabled-other";
		sender.sendMessage(messages.get(path, Collections.singletonMap("target", target.getName())));
		messages.send(target, enabled ? "buildmode.enabled" : "buildmode.disabled",
				Collections.<String, String>emptyMap());
		return CommandResult.SUCCESS;
	}
}
