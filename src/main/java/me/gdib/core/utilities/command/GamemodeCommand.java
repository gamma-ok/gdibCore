package me.gdib.core.utilities.command;

import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.CoreContext;

/** Handles /gamemode and the fixed-mode shortcuts /gms, /gmc, /gma and /gmsp. */
public final class GamemodeCommand implements CoreCommand {

    private final CoreContext context;
    private final GameMode fixedMode;

    public GamemodeCommand(CoreContext context, GameMode fixedMode) {
        this.context = context;
        this.fixedMode = fixedMode;
    }

    @Override
    public String getName() {
        if (fixedMode == null) return "gamemode";
        switch (fixedMode) {
            case SURVIVAL: return "gms";
            case CREATIVE: return "gmc";
            case ADVENTURE: return "gma";
            case SPECTATOR: return "gmsp";
            default: throw new IllegalStateException("Unsupported fixed game mode.");
        }
    }

    @Override
    public String getDescription() {
        return fixedMode == null ? "Change a player's game mode." : "Set your game mode to " + fixedMode.name() + ".";
    }

    @Override
    public String getUsage() {
        return fixedMode == null ? "§cUsage: /gamemode <survival|creative|adventure|spectator|0|1|2|3> [player]"
                : "§cUsage: /" + getName() + " [player]";
    }

    @Override
    public CommandResult execute(CommandContext commandContext) {
        CommandSender sender = commandContext.getSender();
        MessageManager messages = context.getService(MessageManager.class);

        GameMode mode = fixedMode;
        Player target;

        if (fixedMode == null) {
            if (commandContext.getArgumentCount() < 1 || commandContext.getArgumentCount() > 2) {
                return CommandResult.USAGE_ERROR;
            }
            mode = parseMode(commandContext.getArgument(0));
            if (mode == null) {
                sender.sendMessage(messages.get("utilities.gamemode.invalid-mode"));
                return CommandResult.SUCCESS;
            }
            if (commandContext.getArgumentCount() == 2) {
                if (!sender.hasPermission("gdib.command.gamemode.others")) return CommandResult.NO_PERMISSION;
                target = Bukkit.getPlayerExact(commandContext.getArgument(1));
                if (target == null) {
                    sender.sendMessage(messages.get("general.player-not-found",
                            java.util.Collections.singletonMap("player", commandContext.getArgument(1))));
                    return CommandResult.SUCCESS;
                }
                target.setGameMode(mode);
                sender.sendMessage(messages.get("utilities.gamemode.changed-other",
                        values("player", target.getName(), "mode", display(mode))));
                target.sendMessage(messages.get("utilities.gamemode.changed",
                        values("mode", display(mode))));
                return CommandResult.SUCCESS;
            }
        } else {
            if (commandContext.getArgumentCount() > 1) {
                return CommandResult.USAGE_ERROR;
            }

            if (commandContext.getArgumentCount() == 1) {
                if (!sender.hasPermission("gdib.command.gamemode.others")) {
                    return CommandResult.NO_PERMISSION;
                }

                String targetName = commandContext.getArgument(0);
                target = Bukkit.getPlayerExact(targetName);
                if (target == null) {
                    sender.sendMessage(messages.get("general.player-not-found",
                            java.util.Collections.singletonMap("player", targetName)));
                    return CommandResult.SUCCESS;
                }

                target.setGameMode(mode);
                sender.sendMessage(messages.get("utilities.gamemode.changed-other",
                        values("player", target.getName(), "mode", display(mode))));
                target.sendMessage(messages.get("utilities.gamemode.changed",
                        values("mode", display(mode))));
                return CommandResult.SUCCESS;
            }
        }

        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.get("general.player-only"));
            return CommandResult.SUCCESS;
        }
        if (!sender.hasPermission("gdib.command.gamemode")) return CommandResult.NO_PERMISSION;
        target = (Player) sender;
        target.setGameMode(mode);
        sender.sendMessage(messages.get("utilities.gamemode.changed", values("mode", display(mode))));
        return CommandResult.SUCCESS;
    }

    private GameMode parseMode(String input) {
        if (input == null) return null;
        switch (input.toLowerCase(Locale.ROOT)) {
            case "0": case "s": case "survival": return GameMode.SURVIVAL;
            case "1": case "c": case "creative": return GameMode.CREATIVE;
            case "2": case "a": case "adventure": return GameMode.ADVENTURE;
            case "3": case "sp": case "spec": case "spectator": return GameMode.SPECTATOR;
            default: return null;
        }
    }

    private String display(GameMode mode) {
        return mode.name().toLowerCase(Locale.ROOT);
    }

    private java.util.Map<String, String> values(String... pairs) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) result.put(pairs[i], pairs[i + 1]);
        return result;
    }
}
