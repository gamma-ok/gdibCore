package me.gdib.core.modules.cooldowns.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.service.CombatServiceImpl;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig;
import me.gdib.core.modules.cooldowns.model.CooldownInstance;
import me.gdib.core.modules.cooldowns.service.CooldownService;

/** Central administration and inspection command for all gdibCore cooldowns. */
public final class CooldownCommand implements CoreCommand {
	private static final String RESET_SELF = "gdib.command.cooldown.reset.self";
	private static final String RESET_OTHERS = "gdib.command.cooldown.reset.others";
	private static final String CHECK_SELF = "gdib.command.cooldown.check.self";
	private static final String CHECK_OTHERS = "gdib.command.cooldown.check.others";
	private static final String ALL = "all";
	private final CooldownService cooldowns;
	private final CombatService combat;
	private final MessageManager messages;
	private final Map<String, CooldownsConfig.CooldownDefinition> definitions;

	public CooldownCommand(CooldownService cooldowns, CombatService combat, CooldownsConfig configuration,
			MessageManager messages) {
		if (cooldowns == null || combat == null || configuration == null || messages == null)
			throw new IllegalArgumentException("Cooldown command dependencies are required");
		this.cooldowns = cooldowns;
		this.combat = combat;
		this.messages = messages;
		this.definitions = configuration.getCooldowns();
	}

	@Override
	public String getName() {
		return "cooldown";
	}

	@Override
	public String getDescription() {
		return "Reset or inspect player cooldowns.";
	}

	@Override
	public String getUsage() {
		return "/cooldown <reset|check>";
	}

	@Override
	public String getUsage(CommandContext context) {
		String sub = context.getArgumentCount() > 0 ? context.getArgument(0).toLowerCase(Locale.ROOT) : "";
		if ("reset".equals(sub))
			return "/cooldown reset <action|all> [player]";
		if ("check".equals(sub))
			return "/cooldown check [player]";
		return "/cooldown <reset|check>";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		if (context.getArgumentCount() == 0) {
			sendHelp(context.getSender());
			return CommandResult.SUCCESS;
		}
		String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
		if ("help".equals(sub)) {
			if (context.getArgumentCount() != 1)
				return CommandResult.USAGE_ERROR;
			sendHelp(context.getSender());
			return CommandResult.SUCCESS;
		}
		if ("reset".equals(sub))
			return executeReset(context);
		if ("check".equals(sub))
			return executeCheck(context);
		sendHelp(context.getSender());
		return CommandResult.SUCCESS;
	}

	private void sendHelp(CommandSender sender) {
		boolean canReset = sender.hasPermission(RESET_SELF) || sender.hasPermission(RESET_OTHERS);
		boolean canCheck = sender.hasPermission(CHECK_SELF) || sender.hasPermission(CHECK_OTHERS);

		if (!canReset && !canCheck) {
			send(sender, "general.no-permission");
			return;
		}

		for (String line : messages.getList("cooldowns.help")) {
			if (line.contains("/cooldown reset") && !canReset)
				continue;
			if (line.contains("/cooldown check") && !canCheck)
				continue;

			if (line.contains("/cooldown reset")) {
				if (!sender.hasPermission(RESET_OTHERS))
					line = line.replace(" [player]", "");
				else if (!sender.hasPermission(RESET_SELF))
					line = line.replace("[player]", "<player>");
			}
			if (line.contains("/cooldown check")) {
				if (!sender.hasPermission(CHECK_OTHERS))
					line = line.replace(" [player]", "");
				else if (!sender.hasPermission(CHECK_SELF))
					line = line.replace("[player]", "<player>");
			}

			sender.sendMessage(line);
		}
	}

	@Override
	public java.util.List<String> tabComplete(me.gdib.core.common.command.CommandContext context) {
		CommandSender sender = context.getSender();
		int count = context.getArgumentCount();
		if (count == 1) {
			java.util.List<String> options = new java.util.ArrayList<>();
			if (sender.hasPermission(RESET_SELF) || sender.hasPermission(RESET_OTHERS)) options.add("reset");
			if (sender.hasPermission(CHECK_SELF) || sender.hasPermission(CHECK_OTHERS)) options.add("check");
			return options;
		}
		String sub = context.getArgument(0) == null ? "" : context.getArgument(0).toLowerCase(Locale.ROOT);
		if (count == 2 && "reset".equals(sub) && (sender.hasPermission(RESET_SELF) || sender.hasPermission(RESET_OTHERS))) {
			java.util.List<String> options = new java.util.ArrayList<>(definitions.keySet());
			options.add(ALL);
			return options;
		}
		if (count == 2 && "check".equals(sub) && sender.hasPermission(CHECK_OTHERS))
			return onlinePlayers();
		if (count == 3 && "reset".equals(sub) && sender.hasPermission(RESET_OTHERS))
			return onlinePlayers();
		return java.util.Collections.emptyList();
	}

	private java.util.List<String> onlinePlayers() {
		java.util.List<String> names = new java.util.ArrayList<>();
		for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
		return names;
	}

	private CommandResult executeReset(CommandContext context) {
		CommandSender sender = context.getSender();
		int count = context.getArgumentCount();
		if (count < 2 || count > 3)
			return CommandResult.USAGE_ERROR;
		boolean other = count == 3;
		Player target;
		if (other) {
			if (!sender.hasPermission(RESET_OTHERS))
				return noPermission(sender);
			target = findPlayer(sender, context.getArgument(2));
			if (target == null)
				return CommandResult.SUCCESS;
		} else {
			if (!(sender instanceof Player)) {
				send(sender, "general.player-only");
				return CommandResult.SUCCESS;
			}
			if (!sender.hasPermission(RESET_SELF))
				return noPermission(sender);
			target = (Player) sender;
		}

		String action = context.getArgument(1).toLowerCase(Locale.ROOT);
		if (ALL.equals(action)) {
			int reset = resetAll(target.getUniqueId());
			if (reset == 0)
				send(sender, "cooldowns.reset.not-active");
			else if (other)
				send(sender, "cooldowns.reset.all-other", Collections.singletonMap("player", target.getName()));
			else
				send(sender, "cooldowns.reset.all-self");
			return CommandResult.SUCCESS;
		}
		if (!definitions.containsKey(action)) {
			send(sender, "cooldowns.reset.invalid-action", Collections.singletonMap("action", action));
			return CommandResult.SUCCESS;
		}
		if (!resetOne(target.getUniqueId(), action))
			send(sender, "cooldowns.reset.not-active");
		else if (other)
			send(sender, "cooldowns.reset.other", actionPlaceholders(action, target.getName()));
		else
			send(sender, "cooldowns.reset.self", Collections.singletonMap("action", display(action)));
		return CommandResult.SUCCESS;
	}

	private CommandResult executeCheck(CommandContext context) {
		CommandSender sender = context.getSender();
		int count = context.getArgumentCount();
		if (count > 2)
			return CommandResult.USAGE_ERROR;
		boolean other = count == 2;
		Player target;
		if (other) {
			if (!sender.hasPermission(CHECK_OTHERS))
				return noPermission(sender);
			target = findPlayer(sender, context.getArgument(1));
			if (target == null)
				return CommandResult.SUCCESS;
		} else {
			if (!(sender instanceof Player)) {
				send(sender, "general.player-only");
				return CommandResult.SUCCESS;
			}
			if (!sender.hasPermission(CHECK_SELF))
				return noPermission(sender);
			target = (Player) sender;
		}

		java.util.List<CooldownInstance> active = cooldowns.getActive(target.getUniqueId());
		Map<String, String> header = Collections.singletonMap("player", target.getName());
		send(sender, "cooldowns.check.header", header);
		if (active.isEmpty()) {
			send(sender, "cooldowns.check.empty", header);
			return CommandResult.SUCCESS;
		}
		for (CooldownInstance instance : active) {
			Map<String, String> values = new HashMap<>();
			values.put("action", display(instance.getCooldownId()));
			values.put("time", String.valueOf(instance.getRemainingSeconds()));
			values.put("player", target.getName());
			send(sender, "cooldowns.check.entry", values);
		}
		return CommandResult.SUCCESS;
	}

	private Player findPlayer(CommandSender sender, String name) {
		Player player = Bukkit.getPlayerExact(name);
		if (player == null)
			send(sender, "general.player-not-found", Collections.singletonMap("player", name));
		return player;
	}

	private int resetAll(UUID playerId) {
		int count = 0;
		for (String id : new ArrayList<>(definitions.keySet()))
			if (resetOne(playerId, id))
				count++;
		return count;
	}

	private boolean resetOne(UUID playerId, String action) {
		if (CombatServiceImpl.COOLDOWN_ID.equalsIgnoreCase(action))
			return combat.reset(playerId);
		return cooldowns.cancel(playerId, action);
	}

	private Map<String, String> actionPlaceholders(String action, String player) {
		Map<String, String> values = new HashMap<>();
		values.put("action", display(action));
		values.put("player", player);
		return values;
	}

	private String display(String action) {
		return action.replace('-', ' ');
	}

	private void send(CommandSender sender, String path) {
		sender.sendMessage(messages.format(messages.get(path)));
	}

	private void send(CommandSender sender, String path, Map<String, String> values) {
		sender.sendMessage(messages.get(path, values));
	}

	private CommandResult noPermission(CommandSender sender) {
		send(sender, "general.no-permission");
		return CommandResult.SUCCESS;
	}
}
