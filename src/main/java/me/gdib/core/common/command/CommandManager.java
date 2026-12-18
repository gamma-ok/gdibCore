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
		CoreCommand coreCommand = commands.get(normalizeName(command.getName()));
		if (coreCommand == null)
			return Collections.emptyList();
		List<String> candidates = coreCommand.tabComplete(new CommandContext(sender, args));
		if (candidates == null || args.length == 0)
			return Collections.emptyList();
		String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
		return candidates.stream().filter(value -> value != null && value.toLowerCase(Locale.ROOT).startsWith(prefix))
				.distinct().sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.toList());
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
