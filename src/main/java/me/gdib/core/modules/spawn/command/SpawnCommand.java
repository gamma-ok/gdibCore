package me.gdib.core.modules.spawn.command;

import java.util.Collections;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.spawn.service.SpawnService;

public final class SpawnCommand implements CoreCommand {
    private final SpawnService spawnService;
    private final MessageManager messages;

    public SpawnCommand(SpawnService spawnService, MessageManager messages) {
        this.spawnService = spawnService;
        this.messages = messages;
    }

    @Override public String getName() { return "spawn"; }
    @Override public String getDescription() { return "Teleport to the server spawn."; }
    @Override public String getUsage() { return "§cUsage: /spawn [player]"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        int count = context.getArgumentCount();
        if (count > 1) return CommandResult.USAGE_ERROR;

        if (count == 0) {
            if (!(sender instanceof Player)) {
                sender.sendMessage(messages.get("general.player-only"));
                return CommandResult.SUCCESS;
            }
            if (!sender.hasPermission("gdib.spawn.use")) {
                sender.sendMessage(messages.get("general.no-permission"));
                return CommandResult.SUCCESS;
            }
            spawnService.requestTeleport((Player) sender);
            return CommandResult.SUCCESS;
        }

        if (!sender.hasPermission("gdib.spawn.others")) {
            sender.sendMessage(messages.get("general.no-permission"));
            return CommandResult.SUCCESS;
        }

        Player target = Bukkit.getPlayerExact(context.getArgument(0));
        if (target == null) {
            sender.sendMessage(messages.get("general.player-not-found"));
            return CommandResult.SUCCESS;
        }

        if (spawnService.isInCombat(target)) {
            sender.sendMessage(messages.get("spawn.target-in-combat", Collections.singletonMap("player", target.getName())));
            return CommandResult.SUCCESS;
        }

        if (spawnService.teleportOther(target)) {
            sender.sendMessage(messages.get("spawn.teleport-other",
                    Collections.singletonMap("player", target.getName())));
        }
        return CommandResult.SUCCESS;
    }
}
