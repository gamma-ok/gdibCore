package me.gdib.core.common.command;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import me.gdib.core.common.message.MessageManager;

public final class CommandManager implements CommandExecutor, TabCompleter {

	private final JavaPlugin plugin;
	private final Map<String, CoreCommand> commands;
	private final MessageManager messages;

	public CommandManager(JavaPlugin plugin, MessageManager messages) {
		this.plugin = Objects.requireNonNull(plugin, "Plugin cannot be null");
		this.messages = Objects.requireNonNull(messages, "MessageManager cannot be null");

		this.commands = new LinkedHashMap<>();
	}

	// =========================================================
	// COMMAND REGISTRATION
	// =========================================================

	public void registerCommand(CoreCommand coreCommand) {
		ensureMainThread();

		Objects.requireNonNull(coreCommand, "Command cannot be null");

		String name = normalizeName(coreCommand.getName());

		if (name.isEmpty()) {
			throw new IllegalArgumentException("Command name cannot be empty.");
		}

		if (commands.containsKey(name)) {
			throw new IllegalArgumentException("Command is already registered: " + name);
		}

		PluginCommand pluginCommand = plugin.getCommand(name);

		if (pluginCommand == null) {
			throw new IllegalArgumentException("Command is not declared in plugin.yml: " + name);
		}

		pluginCommand.setExecutor(this);
		pluginCommand.setTabCompleter(this);
		commands.put(name, coreCommand);

		plugin.getLogger().info("Registered command: /" + name);
	}

	public void unregisterCommand(String name) {
		ensureMainThread();

		String normalizedName = normalizeName(name);

		if (commands.remove(normalizedName) != null) {
			plugin.getLogger().info("Unregistered command: /" + normalizedName);
		}
	}

	// =========================================================
	// COMMAND INFORMATION
	// =========================================================

	public CoreCommand getCommand(String name) {
		ensureMainThread();

		return commands.get(normalizeName(name));
	}

	public boolean isRegistered(String name) {
		ensureMainThread();

		return commands.containsKey(normalizeName(name));
	}

	public int getRegisteredCommandCount() {
		ensureMainThread();

		return commands.size();
	}

	// =========================================================
	// COMMAND EXECUTION
	// =========================================================

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] arguments) {
		ensureMainThread();

		String name = normalizeName(command.getName());

		CoreCommand coreCommand = commands.get(name);

		if (coreCommand == null) {
			return true;
		}

		try {
			CommandContext context = new CommandContext(sender, arguments);

			CommandResult result = coreCommand.execute(context);

			if (result == null) {
				result = CommandResult.ERROR;
			}

			switch (result) {

			case SUCCESS:
				return true;

			case USAGE_ERROR: {
				String usage = normalizeUsage(coreCommand.getUsage(context));
				Map<String, String> usageValues = new HashMap<>();
				usageValues.put("usage", usage);
				sender.sendMessage(messages.get("general.command-usage", usageValues));
				return true;
			}

			case NO_PERMISSION:
				sender.sendMessage(messages.get("general.no-permission"));
				return true;

			case ERROR:
				sender.sendMessage("§cAn error occurred while executing this command.");
				return true;

			default:
				return true;
			}

		} catch (RuntimeException exception) {
			plugin.getLogger().log(Level.SEVERE, "An error occurred while executing command: /" + name, exception);

			sender.sendMessage("§cAn unexpected error occurred.");

			return true;
		}
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		ensureMainThread();
		String commandName = normalizeName(command.getName());
		CoreCommand coreCommand = commands.get(commandName);
		if (coreCommand == null || !hasCompletionPermission(sender, commandName, args)
				|| !hasArgumentCompletionPermission(sender, commandName, args))
			return Collections.emptyList();
		CommandContext context = new CommandContext(sender, args);
		List<String> candidates = coreCommand.tabComplete(context);
		if (candidates == null || candidates.isEmpty())
			candidates = genericTabComplete(commandName, context);
		if (candidates == null || args.length == 0)
			return Collections.emptyList();
		String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
		return candidates.stream().filter(value -> value != null && value.toLowerCase(Locale.ROOT).startsWith(prefix))
				.distinct().sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.toList());
	}

	private boolean hasCompletionPermission(CommandSender sender, String commandName, String[] args) {
		if ("itemcleaner".equals(commandName))
			return sender.hasPermission("gdib.itemcleaner.use");
		if ("cooldown".equals(commandName)) {
			if (args == null || args.length == 0 || args[0].trim().isEmpty()) return sender.hasPermission("gdib.command.cooldown.reset.self")
					|| sender.hasPermission("gdib.command.cooldown.reset.others")
					|| sender.hasPermission("gdib.command.cooldown.check.self")
					|| sender.hasPermission("gdib.command.cooldown.check.others");
			String prefix = args[0].toLowerCase(Locale.ROOT);
			return ("reset".startsWith(prefix) && (sender.hasPermission("gdib.command.cooldown.reset.self") || sender.hasPermission("gdib.command.cooldown.reset.others")))
					|| ("check".startsWith(prefix) && (sender.hasPermission("gdib.command.cooldown.check.self") || sender.hasPermission("gdib.command.cooldown.check.others")));
		}
		if ("milestones".equals(commandName))
			return sender.hasPermission("gdib.command.milestonesadmin");
		String permission = "gdib.command." + commandName;
		if (plugin.getDescription().getPermissions().stream().anyMatch(p -> p.getName().equalsIgnoreCase(permission)))
			return sender.hasPermission(permission) || sender.hasPermission(permission + ".others");
		// Commands without a declared permission node are not permission-gated by plugin.yml.
		return true;
	}

	private boolean hasArgumentCompletionPermission(CommandSender sender, String name, String[] args) {
		if (args == null || args.length == 0) return true;
		int index = args.length - 1;
		String permission = null;
		switch (name) {
		case "balance": if (index == 0) permission = "gdib.command.balance.others"; break;
		case "gamemode": if (index == 1) permission = "gdib.command.gamemode.others"; break;
		case "fly": if (index == 0) permission = "gdib.command.fly.others"; break;
		case "playtime": if (index == 0) permission = "gdib.command.playtime.others"; break;
		case "statistics": if (index == 0) permission = "gdib.command.statistics.others"; break;
		case "spawn": if (index == 0) permission = "gdib.command.spawn.others"; break;
		case "nick": if (index == 1) permission = "gdib.command.nick.others"; break;
		case "enderchest": if (index == 0) permission = "gdib.command.enderchest.others"; break;
		case "feed": if (index == 0) permission = "gdib.command.feed.others"; break;
		case "heal": if (index == 0) permission = "gdib.command.heal.others"; break;
		case "ping": if (index == 0) permission = "gdib.command.ping.others"; break;
		case "tp": if (index == 1) permission = "gdib.command.tp.others"; break;
		case "tpauto": if (index == 0) permission = "gdib.command.tpauto.others"; break;
		case "buildmode": if (index == 0) permission = "gdib.command.buildmode.others"; break;
		case "vanish": if (index == 0) permission = "gdib.command.vanish.others"; break;
		case "clearinventory": if (index == 0) permission = "gdib.command.clearinventory.others"; break;
		case "hat": if (index == 0) permission = "gdib.command.hat.others"; break;
		case "speed": if (index >= 2) permission = "gdib.command.speed.others"; break;
		case "god": if (index == 0) permission = "gdib.command.god.others"; break;
		case "effect": if (index == 3) permission = "gdib.command.effect.others"; break;
		case "exp": if (index == 2) permission = "gdib.command.exp.others"; break;
		}
		return permission == null || sender.hasPermission(permission);
	}

	private List<String> genericTabComplete(String name, CommandContext context) {
		int count = context.getArgumentCount();
		if (count == 0) return Collections.emptyList();
		List<String> online = new java.util.ArrayList<>();
		for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) online.add(player.getName());
		String first = context.getArgument(0) == null ? "" : context.getArgument(0).toLowerCase(Locale.ROOT);
		if (count == 1) {
			switch (name) {
			case "gamemode": return java.util.Arrays.asList("survival", "creative", "adventure", "spectator");
			case "tpaccept": { List<String> options = new java.util.ArrayList<>(online); options.add("*"); return options; }
			case "setspawn": return java.util.Arrays.asList("world", "nether", "end");
			case "setexit": return java.util.Arrays.asList("nether", "end");
			case "nick": return java.util.Arrays.asList("off");
			case "leaderboard": return java.util.Arrays.asList("kills", "deaths", "assists", "kdr", "killstreak", "best-killstreak", "level");
			case "cooldown": {
				List<String> options = new java.util.ArrayList<>();
				if (context.getSender().hasPermission("gdib.command.cooldown.reset.self") || context.getSender().hasPermission("gdib.command.cooldown.reset.others")) options.add("reset");
				if (context.getSender().hasPermission("gdib.command.cooldown.check.self") || context.getSender().hasPermission("gdib.command.cooldown.check.others")) options.add("check");
				return options;
			}
			case "spawns": return java.util.Arrays.asList("help");
			case "itemlore": return java.util.Arrays.asList("add", "set", "clear");
			case "tp": case "tpa": case "tpaall": case "tpahere": case "tphere": case "tpall":
			case "freeze": case "inspect": case "vanish": case "buildmode":
			case "fly": case "spawn": case "balance": case "playtime": case "statistics":
			case "enderchest": case "checkinv": case "feed": case "heal": case "ping":
			case "hat": case "skull": case "clearinventory": case "god": case "kill":
			case "sudo": case "effect": case "exp": case "speed":
				return online;
			default: return Collections.emptyList();
			}
		}
		if (count == 2) {
			switch (name) {
			case "gamemode": case "fly": case "spawn": case "nick": case "enderchest": case "feed":
			case "heal": case "ping": case "hat": case "clearinventory": case "god":
				return online;
			case "tp": return online;
			case "cooldown": {
				if ("reset".equals(first)) return java.util.Arrays.asList("all", "combat", "enderpearl", "teleport");
				if ("check".equals(first) && context.getSender().hasPermission("gdib.command.cooldown.check.others")) return online;
				return Collections.emptyList();
			}
			case "time": return java.util.Arrays.asList("day", "night", "0", "1000", "12000", "13000", "18000");
			case "weather": return java.util.Arrays.asList("clear", "rain", "thunder");
			case "day": case "night": return worldNames();
			default: return Collections.emptyList();
			}
		}
		if (count == 3 && "cooldown".equals(name) && ("reset".equals(first) || "check".equals(first)))
			return online;
		return Collections.emptyList();
	}

	private List<String> worldNames() {
		List<String> names = new java.util.ArrayList<>();
		for (org.bukkit.World world : Bukkit.getWorlds()) names.add(world.getName());
		return names;
	}

	// =========================================================
	// CLEANUP
	// =========================================================

	public void clear() {
		ensureMainThread();

		commands.clear();
	}

	// =========================================================
	// INTERNAL UTILITIES
	// =========================================================

	private String normalizeName(String name) {
		if (name == null) {
			return "";
		}

		return name.toLowerCase(Locale.ROOT);
	}

	private String normalizeUsage(String usage) {
		if (usage == null)
			return "";
		String normalized = usage.replaceAll("(?i)§[0-9A-FK-OR]", "").trim();
		normalized = normalized.replaceFirst("(?i)^usage:\\s*", "").trim();
		return normalized;
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException(
					"CommandManager operations must be executed " + "on the main server thread.");
		}
	}
}
