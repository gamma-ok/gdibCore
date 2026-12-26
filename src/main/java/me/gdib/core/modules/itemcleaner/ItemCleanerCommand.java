package me.gdib.core.modules.itemcleaner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;

/** Administrative command for manual dropped-item cleanup. */
public final class ItemCleanerCommand implements CoreCommand {

	private static final String USE = "gdib.itemcleaner.use";
	private static final String CLEAR = "gdib.itemcleaner.clear";
	private static final String CLEAR_WORLD = "gdib.itemcleaner.clear.world";
	private static final String CLEAR_ALL = "gdib.itemcleaner.clear.all";
	private static final String CLEAR_RADIUS = "gdib.itemcleaner.clear.radius";

	private final ItemCleanerManager manager;
	private final MessageManager messages;

	public ItemCleanerCommand(ItemCleanerManager manager, MessageManager messages) {
		if (manager == null || messages == null)
			throw new IllegalArgumentException("ItemCleaner command dependencies are required");
		this.manager = manager;
		this.messages = messages;
	}

	@Override
	public String getName() {
		return "itemcleaner";
	}

	@Override
	public String getDescription() {
		return "Clean dropped items from worlds.";
	}

	@Override
	public String getUsage() {
		return "/itemcleaner [clear]";
	}

	@Override
	public String getUsage(CommandContext context) {
		if (context.getArgumentCount() >= 2 && "clear".equalsIgnoreCase(context.getArgument(0))
				&& "radius".equalsIgnoreCase(context.getArgument(1)))
			return "/itemcleaner clear radius <amount>";
		if (context.getArgumentCount() >= 1 && "clear".equalsIgnoreCase(context.getArgument(0)))
			return "/itemcleaner clear [world|all]";
		return getUsage();
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission(USE)) {
			send(sender, "general.no-permission");
			return CommandResult.SUCCESS;
		}

		if (context.getArgumentCount() == 0) {
			sendHelp(sender);
			return CommandResult.SUCCESS;
		}

		if (context.getArgumentCount() == 1 && "help".equalsIgnoreCase(context.getArgument(0))) {
			sendHelp(sender);
			return CommandResult.SUCCESS;
		}

		if (!"clear".equalsIgnoreCase(context.getArgument(0))) {
			send(sender, "general.invalid-argument");
			return CommandResult.SUCCESS;
		}

		if (context.getArgumentCount() == 1) {
			if (!sender.hasPermission(CLEAR))
				return noPermission(sender);
			if (!(sender instanceof Player)) {
				send(sender, "general.player-only");
				return CommandResult.SUCCESS;
			}
			World world = ((Player) sender).getWorld();
			manager.sendResult(sender, manager.clearWorld(world));
			return CommandResult.SUCCESS;
		}

		String target = context.getArgument(1).toLowerCase(Locale.ROOT);
		if ("radius".equals(target)) {
			return clearRadius(context);
		}
		if ("all".equals(target)) {
			if (context.getArgumentCount() != 2)
				return CommandResult.USAGE_ERROR;
			if (!sender.hasPermission(CLEAR_ALL))
				return noPermission(sender);
			manager.sendResult(sender, manager.clearAllWorlds());
			return CommandResult.SUCCESS;
		}

		if (context.getArgumentCount() != 2)
			return CommandResult.USAGE_ERROR;
		if (!sender.hasPermission(CLEAR_WORLD))
			return noPermission(sender);

		String worldName = resolveWorldName(target);
		if (worldName == null) {
			send(sender, "item-cleaner.commands.invalid-world");
			return CommandResult.SUCCESS;
		}
		World world = Bukkit.getWorld(worldName);
		if (world == null) {
			send(sender, "item-cleaner.commands.invalid-world");
			return CommandResult.SUCCESS;
		}
		manager.sendResult(sender, manager.clearWorld(world));
		return CommandResult.SUCCESS;
	}

	private CommandResult clearRadius(CommandContext context) {
		CommandSender sender = context.getSender();
		if (context.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		if (!sender.hasPermission(CLEAR_RADIUS))
			return noPermission(sender);
		if (!(sender instanceof Player)) {
			send(sender, "general.player-only");
			return CommandResult.SUCCESS;
		}

		double radius;
		try {
			radius = Double.parseDouble(context.getArgument(2));
		} catch (NumberFormatException exception) {
			send(sender, "general.invalid-number");
			return CommandResult.SUCCESS;
		}
		if (!Double.isFinite(radius) || radius <= 0.0D || !Double.isFinite(radius * radius)) {
			send(sender, "general.invalid-number");
			return CommandResult.SUCCESS;
		}

		Player player = (Player) sender;
		manager.sendResult(sender, manager.clearRadius(player.getLocation(), radius));
		return CommandResult.SUCCESS;
	}

	private String resolveWorldName(String dimension) {
		switch (dimension) {
		case "world":
			return "world";
		case "nether":
			return "world_nether";
		case "end":
			return "world_the_end";
		default:
			return null;
		}
	}

	private void sendHelp(CommandSender sender) {
		for (String line : messages.getList("item-cleaner.commands.help"))
			sender.sendMessage(line);
	}

	private void send(CommandSender sender, String path) {
		sender.sendMessage(messages.get(path));
	}

	private CommandResult noPermission(CommandSender sender) {
		send(sender, "general.no-permission");
		return CommandResult.SUCCESS;
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		CommandSender sender = context.getSender();
		List<String> result = new ArrayList<>();
		if (!sender.hasPermission(USE)) return result;
		if (context.getArgumentCount() == 1) {
			if (sender.hasPermission(CLEAR) || sender.hasPermission(CLEAR_WORLD)
					|| sender.hasPermission(CLEAR_ALL) || sender.hasPermission(CLEAR_RADIUS)) result.add("clear");
			result.add("help");
		} else if (context.getArgumentCount() == 2 && "clear".equalsIgnoreCase(context.getArgument(0))) {
			if (sender.hasPermission(CLEAR_WORLD))
				for (World world : Bukkit.getWorlds()) result.add(world.getName());
			if (sender.hasPermission(CLEAR_ALL)) result.add("all");
			if (sender.hasPermission(CLEAR_RADIUS)) result.add("radius");
		}
		return result;
	}
}
