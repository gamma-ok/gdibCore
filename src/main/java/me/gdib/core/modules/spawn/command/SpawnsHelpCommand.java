package me.gdib.core.modules.spawn.command;

import org.bukkit.command.CommandSender;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;

/** Displays only the administrative spawn commands the sender can access. */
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
        return "Display Spawns administration commands.";
    }

    @Override
    public String getUsage() {
        return "§cUsage: /spawns";
    }

    @Override
    public CommandResult execute(CommandContext context) {
        // /spawns is a help endpoint: unexpected arguments should not produce
        // a generic usage error; show the available commands instead.
        CommandSender sender = context.getSender();
        boolean canSetSpawn = sender.hasPermission("gdib.command.setspawn");
        boolean canSetExit = sender.hasPermission("gdib.command.setexit");

        if (!canSetSpawn && !canSetExit) {
            sender.sendMessage(messages.get("general.no-permission"));
            return CommandResult.SUCCESS;
        }

        for (String line : messages.getList("spawns.help")) {
            if (line.contains("/setspawn") && !canSetSpawn) continue;
            if (line.contains("/setexit") && !canSetExit) continue;
            sender.sendMessage(line);
        }
        return CommandResult.SUCCESS;
    }
}
