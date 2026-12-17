package me.gdib.core.economy.command;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.command.CommandSender;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.economy.EconomyManager;
import me.gdib.core.economy.model.EconomyAccountEntry;

/** Displays the richest player accounts known to gdibCore. */
public final class BaltopCommand implements CoreCommand {
    private static final int LIMIT = 10;
    private final EconomyManager economy;
    private final MessageManager messages;

    public BaltopCommand(EconomyManager economy, MessageManager messages) {
        this.economy = economy;
        this.messages = messages;
    }

    @Override public String getName() { return "baltop"; }
    @Override public String getDescription() { return "Display the richest known player accounts."; }
    @Override public String getUsage() { return "§cUsage: /baltop"; }

    @Override public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.getArgumentCount() != 0) return CommandResult.USAGE_ERROR;
        if (!sender.hasPermission("gdib.command.baltop")) return CommandResult.NO_PERMISSION;
        if (!economy.isAvailable()) {
            sender.sendMessage(messages.get("economy.unavailable"));
            return CommandResult.SUCCESS;
        }
        List<EconomyAccountEntry> entries = economy.getTopBalances(LIMIT);
        StringBuilder renderedEntries = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            EconomyAccountEntry entry = entries.get(i);
            Map<String, String> values = new HashMap<>();
            values.put("pos", Integer.toString(i + 1));
            values.put("player", entry.getName());
            values.put("balance", economy.format(entry.getBalance()));
            if (renderedEntries.length() > 0) renderedEntries.append('\n');
            renderedEntries.append(messages.get("economy.baltop.entry", values));
        }

        for (String line : messages.getList("economy.baltop.format")) {
            if (line.contains("{entries}")) {
                if (entries.isEmpty()) sender.sendMessage(line.replace("{entries}", messages.get("economy.baltop.empty")));
                else for (String entryLine : renderedEntries.toString().split("\\n")) sender.sendMessage(entryLine);
            } else {
                sender.sendMessage(line);
            }
        }
        return CommandResult.SUCCESS;
    }
}
