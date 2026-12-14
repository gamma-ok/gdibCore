package me.gdib.core.modules.spawn.command;

import java.util.Locale;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.spawn.service.SpawnService;

public final class SetSpawnCommand implements CoreCommand {
    private final SpawnService spawnService;
    private final MessageManager messages;

    public SetSpawnCommand(SpawnService spawnService, MessageManager messages) {
        this.spawnService = spawnService;
        this.messages = messages;
    }

    @Override
    public String getName() {
        return "setspawn";
    }

    @Override
    public String getDescription() {
        return "Set a dimension spawn location.";
    }

    @Override
    public String getUsage() {
        return "§cUsage: /setspawn [world|nether|end]";
    }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.getArgumentCount() > 1) return CommandResult.USAGE_ERROR;
        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.get("general.player-only"));
            return CommandResult.SUCCESS;
        }
        if (!sender.hasPermission("gdib.command.setspawn")) {
            sender.sendMessage(messages.get("general.no-permission"));
            return CommandResult.SUCCESS;
        }

        String dimension = context.getArgumentCount() == 0 ? "world"
                : context.getArgument(0).toLowerCase(Locale.ROOT);
        if (!dimension.equals("world") && !dimension.equals("nether") && !dimension.equals("end")) {
            return CommandResult.USAGE_ERROR;
        }

        Player player = (Player) sender;
        if (!spawnService.isWorldAllowed(player.getWorld())) {
            sender.sendMessage(messages.get("worlds.access-denied"));
            return CommandResult.SUCCESS;
        }
        if (!spawnService.setSpawn(player, dimension)) {
            sender.sendMessage(messages.get("spawns.wrong-dimension"));
        }
        return CommandResult.SUCCESS;
    }
}
