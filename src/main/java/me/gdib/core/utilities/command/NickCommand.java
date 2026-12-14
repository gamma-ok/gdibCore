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
import me.gdib.core.utilities.service.NicknameService;

/** Sets or removes a permanent display nickname. */
public final class NickCommand implements CoreCommand {
    private final NicknameService nicknames;
    private final MessageManager messages;

    public NickCommand(NicknameService nicknames, MessageManager messages) {
        this.nicknames = nicknames;
        this.messages = messages;
    }

    @Override public String getName() { return "nick"; }
    @Override public String getDescription() { return "Set or remove a permanent display nickname."; }
    @Override public String getUsage() { return "§cUsage: /nick <nickname|off> [player]"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        int count = context.getArgumentCount();
        if (count < 1 || count > 2) return CommandResult.USAGE_ERROR;

        if (!nicknames.isReady()) {
            sender.sendMessage(messages.get("utilities.nick.loading"));
            return CommandResult.SUCCESS;
        }

        boolean other = count == 2;
        Player target;
        if (other) {
            if (!sender.hasPermission("gdib.command.nick.others")) return CommandResult.NO_PERMISSION;
            String targetName = context.getArgument(1);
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
            if (!sender.hasPermission("gdib.command.nick")) return CommandResult.NO_PERMISSION;
            target = (Player) sender;
        }

        String nickname = context.getArgument(0);
        if ("off".equalsIgnoreCase(nickname)) {
            nicknames.clear(target).whenComplete((ignored, error) -> {
                if (error != null) {
                    Bukkit.getLogger().severe("[Utilities] Could not remove nickname for " + target.getUniqueId()
                            + ": " + error.getMessage());
                }
            });
            if (other) {
                Map<String, String> values = new HashMap<>();
                values.put("player", target.getName());
                sender.sendMessage(messages.get("utilities.nick.removed-other", values));
                target.sendMessage(messages.get("utilities.nick.removed"));
            } else {
                sender.sendMessage(messages.get("utilities.nick.removed"));
            }
            return CommandResult.SUCCESS;
        }

        String validation = nicknames.validate(nickname);
        if (validation != null) {
            Map<String, String> values = new HashMap<>();
            values.put("max", String.valueOf(nicknames.getMaxLength()));
            sender.sendMessage(messages.get("utilities.nick.invalid-" + validation, values));
            return CommandResult.SUCCESS;
        }

        nicknames.set(target, nickname).whenComplete((ignored, error) -> {
            if (error != null) {
                Bukkit.getLogger().severe("[Utilities] Could not save nickname for " + target.getUniqueId()
                        + ": " + error.getMessage());
            }
        });

        Map<String, String> values = new HashMap<>();
        values.put("player", target.getName());
        values.put("nickname", nickname);
        if (other) {
            sender.sendMessage(messages.get("utilities.nick.changed-other", values));
            target.sendMessage(messages.get("utilities.nick.changed", values));
        } else {
            sender.sendMessage(messages.get("utilities.nick.changed", values));
        }
        return CommandResult.SUCCESS;
    }
}
