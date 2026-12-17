package me.gdib.core.economy.command;

import java.util.Collections;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.economy.EconomyService;

/** Displays the balance held by the active economy provider. */
public final class BalanceCommand implements CoreCommand {
    private final EconomyService economy;
    private final MessageManager messages;
    public BalanceCommand(EconomyService economy, MessageManager messages) { this.economy = economy; this.messages = messages; }
    @Override public String getName() { return "balance"; }
    @Override public String getDescription() { return "View your balance or another player's balance."; }
    @Override public String getUsage() { return "§cUsage: /balance [player]"; }

    @Override public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.getArgumentCount() > 1) return CommandResult.USAGE_ERROR;
        if (!economy.isAvailable()) { sender.sendMessage(messages.get("economy.unavailable")); return CommandResult.SUCCESS; }
        OfflinePlayer target;
        boolean self = context.getArgumentCount() == 0;
        if (self) {
            if (!(sender instanceof Player)) { sender.sendMessage(messages.get("general.player-only")); return CommandResult.SUCCESS; }
            if (!sender.hasPermission("gdib.command.balance")) return CommandResult.NO_PERMISSION;
            target = (Player) sender;
        } else {
            if (!sender.hasPermission("gdib.command.balance.others")) return CommandResult.NO_PERMISSION;
            String name = context.getArgument(0);
            Player online = Bukkit.getPlayerExact(name);
            target = online != null ? online : Bukkit.getOfflinePlayer(name);
            if (target.getName() == null || !target.hasPlayedBefore() && online == null) {
                sender.sendMessage(messages.get("general.player-not-found", Collections.singletonMap("player", name)));
                return CommandResult.SUCCESS;
            }
        }
        UUID id = target.getUniqueId();
        if (self && economy instanceof me.gdib.core.economy.EconomyManager) {
            ((me.gdib.core.economy.EconomyManager) economy).createAccount(id, target.getName());
        }
        if (!economy.hasAccount(id)) {
            sender.sendMessage(messages.get("economy.account-not-found", Collections.singletonMap("player", target.getName())));
            return CommandResult.SUCCESS;
        }
        java.util.Map<String, String> values = new java.util.HashMap<>();
        values.put("player", target.getName());
        values.put("balance", economy.format(economy.getBalance(id)));
        sender.sendMessage(messages.get(self ? "economy.balance.self" : "economy.balance.other", values));
        return CommandResult.SUCCESS;
    }
}
