package me.gdib.core.utilities.command;

import java.util.Collections;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.utilities.service.PlaytimeService;

public final class PlaytimeCommand implements CoreCommand {
    private final PlaytimeService playtime;
    private final MessageManager messages;

    public PlaytimeCommand(PlaytimeService playtime, MessageManager messages) {
        this.playtime = playtime;
        this.messages = messages;
    }

    @Override public String getName() { return "playtime"; }
    @Override public String getDescription() { return "View accumulated playtime."; }
    @Override public String getUsage() { return "§cUsage: /playtime [player]"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.getArgumentCount() > 1) return CommandResult.USAGE_ERROR;
        if (!playtime.isReady()) {
            sender.sendMessage(messages.get("utilities.playtime.loading"));
            return CommandResult.SUCCESS;
        }

        Player target;
        if (context.getArgumentCount() == 0) {
            if (!(sender instanceof Player)) {
                sender.sendMessage(messages.get("general.player-only"));
                return CommandResult.SUCCESS;
            }
            if (!sender.hasPermission("gdib.command.playtime")) return CommandResult.NO_PERMISSION;
            target = (Player) sender;
            sender.sendMessage(messages.get("utilities.playtime.self",
                    Collections.singletonMap("playtime", playtime.getFormattedPlaytime(target))));
            return CommandResult.SUCCESS;
        }

        if (!sender.hasPermission("gdib.command.playtime.others")) return CommandResult.NO_PERMISSION;
        String name = context.getArgument(0);
        target = Bukkit.getPlayerExact(name);
        java.util.Map<String, String> values = new java.util.HashMap<>();
        if (target != null) {
            values.put("player", target.getName());
            values.put("playtime", playtime.getFormattedPlaytime(target));
        } else {
            java.util.UUID targetId = playtime.findPlayerIdByName(name);
            if (targetId == null) {
                sender.sendMessage(messages.get("general.player-not-found",
                        Collections.singletonMap("player", name)));
                return CommandResult.SUCCESS;
            }
            values.put("player", name);
            values.put("playtime", playtime.getFormattedPlaytime(targetId));
        }
        sender.sendMessage(messages.get("utilities.playtime.other", values));
        return CommandResult.SUCCESS;
    }
}
