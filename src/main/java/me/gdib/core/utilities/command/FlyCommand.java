package me.gdib.core.utilities.command;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.CoreContext;

/** Toggles flight for the sender or, with permission, another online player. */
public final class FlyCommand implements CoreCommand {

    private final CoreContext context;

    public FlyCommand(CoreContext context) {
        this.context = context;
    }

    @Override
    public String getName() {
        return "fly";
    }

    @Override
    public String getDescription() {
        return "Toggle flight mode for yourself or another player.";
    }

    @Override
    public String getUsage() {
        return "§cUsage: /fly [player]";
    }

    @Override
    public CommandResult execute(CommandContext commandContext) {
        CommandSender sender = commandContext.getSender();
        MessageManager messages = context.getService(MessageManager.class);

        if (commandContext.getArgumentCount() > 1) {
            return CommandResult.USAGE_ERROR;
        }

        Player target;
        boolean other = commandContext.getArgumentCount() == 1;

        if (other) {
            if (!sender.hasPermission("gdib.command.fly.others")) {
                return CommandResult.NO_PERMISSION;
            }

            String targetName = commandContext.getArgument(0);
            target = Bukkit.getPlayerExact(targetName);
            if (target == null) {
                sender.sendMessage(messages.get("general.player-not-found",
                        Collections.singletonMap("player", targetName)));
                return CommandResult.SUCCESS;
            }
        } else {
            if (!(sender instanceof Player)) {
                sender.sendMessage(messages.get("general.player-only"));
                return CommandResult.SUCCESS;
            }
            if (!sender.hasPermission("gdib.command.fly")) {
                return CommandResult.NO_PERMISSION;
            }
            target = (Player) sender;
        }

        boolean enabled = !target.getAllowFlight();
        target.setAllowFlight(enabled);
        if (!enabled && target.isFlying()) {
            target.setFlying(false);
        }

        String state = enabled ? "enabled" : "disabled";
        target.sendMessage(messages.get("utilities.fly." + state));

        if (other) {
            Map<String, String> values = new HashMap<>();
            values.put("player", target.getName());
            sender.sendMessage(messages.get("utilities.fly." + state + "-other", values));
        }

        return CommandResult.SUCCESS;
    }
}
