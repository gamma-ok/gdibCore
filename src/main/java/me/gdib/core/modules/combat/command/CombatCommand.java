package me.gdib.core.modules.combat.command;

import java.util.Collections;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;

/** Status and administrative reset command for combat tags. */
public final class CombatCommand implements CoreCommand {
    private static final String PERMISSION_USE = "gdib.combat.use";
    private static final String PERMISSION_CHECK_OTHERS = "gdib.combat.check.others";
    private static final String PERMISSION_RESET_SELF = "gdib.combat.reset.self";
    private static final String PERMISSION_RESET_OTHERS = "gdib.combat.reset.others";

    private final CombatService combat;
    private final MessageManager messages;

    public CombatCommand(CombatService combat, MessageManager messages) {
        if (combat == null || messages == null) throw new IllegalArgumentException("Combat dependencies are required");
        this.combat = combat;
        this.messages = messages;
    }

    @Override public String getName() { return "combat"; }
    @Override public String getDescription() { return "Check or reset combat status."; }
    @Override public String getUsage() { return "§cUsage: /combat [player|reset [player]]"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        int count = context.getArgumentCount();
        if (count == 0) return showSelf(sender);

        String first = context.getArgument(0);
        if ("reset".equalsIgnoreCase(first)) {
            if (count == 1) return resetSelf(sender);
            if (count == 2) return resetOther(sender, context.getArgument(1));
            return CommandResult.USAGE_ERROR;
        }

        if (count == 1) return showOther(sender, first);
        return CommandResult.USAGE_ERROR;
    }

    private CommandResult showSelf(CommandSender sender) {
        if (!(sender instanceof Player)) {
            send(sender, "general.player-only");
            return CommandResult.SUCCESS;
        }
        if (!sender.hasPermission(PERMISSION_USE)) return noPermission(sender);
        Player player = (Player) sender;
        if (!combat.isInCombat(player)) {
            send(sender, "combat.not-in-combat");
        } else {
            sendRemaining(sender, "combat.remaining", combat.getRemainingSeconds(player));
        }
        return CommandResult.SUCCESS;
    }

    private CommandResult showOther(CommandSender sender, String name) {
        if (!sender.hasPermission(PERMISSION_CHECK_OTHERS)) return noPermission(sender);
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            send(sender, "combat.player-not-found", Collections.singletonMap("player", name));
            return CommandResult.SUCCESS;
        }
        if (!combat.isInCombat(target)) {
            send(sender, "combat.other-not-in-combat", Collections.singletonMap("player", target.getName()));
        } else {
            sendRemaining(sender, "combat.other-remaining", target.getName(), combat.getRemainingSeconds(target));
        }
        return CommandResult.SUCCESS;
    }

    private CommandResult resetSelf(CommandSender sender) {
        if (!(sender instanceof Player)) {
            send(sender, "general.player-only");
            return CommandResult.SUCCESS;
        }
        if (!sender.hasPermission(PERMISSION_RESET_SELF)) return noPermission(sender);
        Player player = (Player) sender;
        if (!combat.reset(player)) {
            send(sender, "combat.not-in-combat");
        } else {
            send(sender, "combat.reset-self");
        }
        return CommandResult.SUCCESS;
    }

    private CommandResult resetOther(CommandSender sender, String name) {
        if (!sender.hasPermission(PERMISSION_RESET_OTHERS)) return noPermission(sender);
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            send(sender, "combat.player-not-found", Collections.singletonMap("player", name));
            return CommandResult.SUCCESS;
        }
        if (!combat.reset(target)) {
            send(sender, "combat.other-not-in-combat", Collections.singletonMap("player", target.getName()));
        } else {
            send(sender, "combat.reset-other", Collections.singletonMap("player", target.getName()));
        }
        return CommandResult.SUCCESS;
    }

    private void sendRemaining(CommandSender sender, String path, long seconds) {
        sendRemaining(sender, path, null, seconds);
    }

    private void sendRemaining(CommandSender sender, String path, String targetName, long seconds) {
        java.util.Map<String, String> placeholders = new java.util.HashMap<>();
        placeholders.put("time", String.valueOf(seconds));
        if (targetName != null) placeholders.put("player", targetName);
        send(sender, path, placeholders);
    }

    private void send(CommandSender sender, String path) {
        sender.sendMessage(messages.format(messages.get(path)));
    }

    private void send(CommandSender sender, String path, java.util.Map<String, String> placeholders) {
        sender.sendMessage(messages.get(path, placeholders));
    }

    private CommandResult noPermission(CommandSender sender) {
        send(sender, "combat.no-permission");
        return CommandResult.SUCCESS;
    }
}
