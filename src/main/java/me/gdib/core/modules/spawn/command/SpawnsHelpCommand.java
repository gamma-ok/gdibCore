package me.gdib.core.modules.spawn.command;

import org.bukkit.command.CommandSender;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;

/** Displays the configurable help section for the Spawns module. */
public final class SpawnsHelpCommand implements CoreCommand {

    private final MessageManager messages;

    public SpawnsHelpCommand(MessageManager messages) {
        if (messages == null) throw new IllegalArgumentException("MessageManager cannot be null");
        this.messages = messages;
    }

    @Override
    public String getName() {
        return "spawns";
    }

    @Override
    public String getDescription() {
        return "Display Spawns module commands.";
    }

    @Override
    public String getUsage() {
        return "§cUsage: /spawns";
    }

    @Override
    public CommandResult execute(CommandContext context) {
        if (context.getArgumentCount() != 0) return CommandResult.USAGE_ERROR;

        CommandSender sender = context.getSender();
        for (String line : messages.getList("spawns.help")) {
            sender.sendMessage(line);
        }
        return CommandResult.SUCCESS;
    }
}
