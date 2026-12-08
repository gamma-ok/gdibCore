package me.gdib.core.modules.spawn.command;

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

    @Override public String getName() { return "setspawn"; }
    @Override public String getDescription() { return "Set the server spawn location."; }
    @Override public String getUsage() { return "§cUsage: /setspawn"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.hasArguments()) return CommandResult.USAGE_ERROR;
        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.get("general.player-only"));
            return CommandResult.SUCCESS;
        }
        if (!sender.hasPermission("gdib.spawn.set")) {
            sender.sendMessage(messages.get("general.no-permission"));
            return CommandResult.SUCCESS;
        }
        spawnService.setSpawn((Player) sender);
        return CommandResult.SUCCESS;
    }
}
