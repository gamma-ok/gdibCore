package me.gdib.core.economy.command;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.economy.EconomyManager;
import me.gdib.core.economy.EconomyResult;

/**
 * Administrative economy operations with repeat-command confirmations for
 * balance mutations.
 */
public final class EconomyAdminCommand implements CoreCommand {
	private final EconomyManager economy;
	private final MessageManager messages;
	private final CoreConfig coreConfig;
	private final Map<String, PendingConfirmation> confirmations = new HashMap<>();

	public EconomyAdminCommand(EconomyManager economy, MessageManager messages, CoreConfig coreConfig) {
		this.economy = economy;
		this.messages = messages;
		this.coreConfig = coreConfig;
	}

	@Override
	public String getName() {
		return "eco";
	}

	@Override
	public String getDescription() {
		return "Manage player economy accounts.";
	}

	@Override
	public String getUsage() {
		return "/eco <give|giveall|take|set|reset|help>";
	}

	@Override
	public String getUsage(CommandContext context) {
		if (context.getArgumentCount() == 0)
			return getUsage();
		String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
		if ("give".equals(sub) || "take".equals(sub) || "set".equals(sub))
			return "/eco " + sub + " <player> <amount>";
        if ("giveall".equals(sub)) return "/eco giveall <amount>";
		if ("reset".equals(sub))
			return "/eco reset <player>";
		return getUsage();
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission("gdib.command.eco"))
			return CommandResult.NO_PERMISSION;
		if (context.getArgumentCount() == 0 || "help".equalsIgnoreCase(context.getArgument(0))) {
			sendHelp(sender);
			return CommandResult.SUCCESS;
		}
		if (!economy.isAvailable()) {
			sender.sendMessage(messages.get("economy.unavailable"));
			return CommandResult.SUCCESS;
		}
		String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
		if ("give".equals(sub) || "take".equals(sub) || "set".equals(sub))
			return mutate(context, sub);
        if ("giveall".equals(sub)) return giveAll(context);
		if ("reset".equals(sub))
			return reset(context);
		sender.sendMessage(
				messages.get("economy.admin.invalid-subcommand", Collections.singletonMap("subcommand", sub)));
		sendHelp(sender);
		return CommandResult.SUCCESS;
	}

	private CommandResult mutate(CommandContext context, String action) {
		if (context.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		CommandSender sender = context.getSender();
		String requestedName = context.getArgument(1);
		UUID targetId = resolveTarget(requestedName);
		if (targetId == null)
			return playerNotFound(sender, requestedName);
		String targetName = resolveName(targetId, requestedName);
		BigDecimal amount = parseAmount(sender, context.getArgument(2), "set".equals(action));
		if (amount == null)
			return CommandResult.SUCCESS;
		String normalized = amount.stripTrailingZeros().toPlainString();
		String fingerprint = action + ":" + targetId + ":" + normalized;
		String command = "/eco " + action + " " + targetName + " " + normalized;
		if (!confirm(sender, fingerprint, command))
			return CommandResult.SUCCESS;

		EconomyResult result;
		double value = amount.doubleValue();
		UUID actorId = sender instanceof Player ? ((Player) sender).getUniqueId() : null;
		if ("give".equals(action))
			result = economy.adminGive(actorId, targetId, targetName, value);
		else if ("take".equals(action))
			result = economy.adminTake(actorId, targetId, value);
		else
			result = economy.adminSet(actorId, targetId, targetName, value);
		return reportMutation(sender, action, targetName, amount, result);
	}

	private CommandResult reset(CommandContext context) {
		if (context.getArgumentCount() != 2)
			return CommandResult.USAGE_ERROR;
		CommandSender sender = context.getSender();
		String requestedName = context.getArgument(1);
		UUID targetId = resolveTarget(requestedName);
		if (targetId == null)
			return playerNotFound(sender, requestedName);
		String targetName = resolveName(targetId, requestedName);
		String fingerprint = "reset:" + targetId;
		if (!confirm(sender, fingerprint, "/eco reset " + targetName))
			return CommandResult.SUCCESS;
		UUID actorId = sender instanceof Player ? ((Player) sender).getUniqueId() : null;
		EconomyResult result = economy.adminSet(actorId, targetId, targetName, 0.0D);
		return reportMutation(sender, "reset", targetName, BigDecimal.ZERO, result);
	}

    private CommandResult giveAll(CommandContext context) {
        if (context.getArgumentCount() != 2) return CommandResult.USAGE_ERROR;
        CommandSender sender = context.getSender();
        BigDecimal amount = parseAmount(sender, context.getArgument(1), false);
        if (amount == null) return CommandResult.SUCCESS;
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (online.isEmpty()) {
            sender.sendMessage(messages.get("economy.admin.giveall-empty"));
            return CommandResult.SUCCESS;
        }
        List<String> ids = new ArrayList<>();
        for (Player player : online) ids.add(player.getUniqueId().toString());
        Collections.sort(ids);
        String normalized = amount.stripTrailingZeros().toPlainString();
        String fingerprint = "giveall:" + normalized + ":" + String.join(",", ids);
        if (!confirm(sender, fingerprint, "/eco giveall " + normalized)) return CommandResult.SUCCESS;
        int delivered = 0;
        double value = amount.doubleValue();
        for (Player player : online) {
            economy.rememberPlayer(player.getUniqueId(), player.getName());
            EconomyResult result = economy.adminGive(sender instanceof Player ? ((Player) sender).getUniqueId() : null,
                    player.getUniqueId(), player.getName(), value);
            if (result != null && result.isSuccess()) delivered++;
        }
        Map<String, String> values = new HashMap<>();
        values.put("amount", economy.format(value));
        values.put("count", String.valueOf(delivered));
        sender.sendMessage(messages.get("economy.admin.giveall-success", values));
        return CommandResult.SUCCESS;
    }

	private CommandResult reportMutation(CommandSender sender, String action, String targetName, BigDecimal amount,
			EconomyResult result) {
		if (result.isSuccess()) {
			Map<String, String> values = new HashMap<>();
			values.put("player", targetName);
			values.put("amount", "reset".equals(action) ? economy.format(0) : economy.format(amount.doubleValue()));
			values.put("balance", economy.format(result.getBalance()));
			values.put("action", action);
			sender.sendMessage(messages.get("economy.admin." + action + "-success", values));
			return CommandResult.SUCCESS;
		}
		String path = result.getStatus() == EconomyResult.Status.INSUFFICIENT_FUNDS ? "economy.admin.insufficient-funds"
				: result.getStatus() == EconomyResult.Status.ACCOUNT_NOT_FOUND ? "economy.account-not-found"
						: result.getStatus() == EconomyResult.Status.INVALID_AMOUNT ? "economy.invalid-amount"
								: "economy.transaction-failed";
		sender.sendMessage(messages.get(path, Collections.singletonMap("player", targetName)));
		return CommandResult.SUCCESS;
	}

	private BigDecimal parseAmount(CommandSender sender, String raw, boolean allowZero) {
		try {
			BigDecimal value = new BigDecimal(raw);
			int providerDigits = economy.getFractionalDigits();
			int digits = providerDigits < 0 ? 8 : Math.min(8, providerDigits);
			if (value.scale() > digits || value.signum() < 0 || (!allowZero && value.signum() == 0))
				throw new NumberFormatException();
			return value.setScale(digits, RoundingMode.UNNECESSARY);
		} catch (NumberFormatException exception) {
			sender.sendMessage(messages.get("economy.invalid-amount"));
			return null;
		}
	}

	private UUID resolveTarget(String name) {
		Player online = Bukkit.getPlayerExact(name);
		if (online != null) {
			economy.rememberPlayer(online.getUniqueId(), online.getName());
			return online.getUniqueId();
		}
		return economy.findKnownAccount(name);
	}

	private String resolveName(UUID id, String fallback) {
		Player online = Bukkit.getPlayer(id);
		if (online != null)
			return online.getName();
		String known = economy.getKnownAccountName(id);
		return known == null ? fallback : known;
	}

	private CommandResult playerNotFound(CommandSender sender, String name) {
		sender.sendMessage(messages.get("general.player-not-found", Collections.singletonMap("player", name)));
		return CommandResult.SUCCESS;
	}

	private boolean confirm(CommandSender sender, String fingerprint, String action) {
        if (!(sender instanceof Player)) return true;
		String key = sender instanceof Player ? ((Player) sender).getUniqueId().toString()
				: "console:" + sender.getName();
		long now = System.nanoTime();
		PendingConfirmation pending = confirmations.get(key);
		if (pending != null && pending.fingerprint.equals(fingerprint) && now <= pending.expiresAt) {
			confirmations.remove(key);
			return true;
		}
		if (pending != null && now > pending.expiresAt) {
			confirmations.remove(key);
			sender.sendMessage(messages.get("general.confirmation-expired"));
		}
		long timeout = coreConfig.getConfirmationTimeoutSeconds();
		confirmations.put(key, new PendingConfirmation(fingerprint, now + TimeUnit.SECONDS.toNanos(timeout)));
		Map<String, String> values = new HashMap<>();
		values.put("seconds", String.valueOf(timeout));
		values.put("action", action);
		sender.sendMessage(messages.get("general.confirmation-required", values));
		return false;
	}

	private void sendHelp(CommandSender sender) {
		for (String line : messages.getList("economy.admin.help"))
			sender.sendMessage(line);
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		if (context.getArgumentCount() == 1)
			return asList("give", "giveall", "take", "set", "reset", "help");
        if (context.getArgumentCount() == 2 && "giveall".equalsIgnoreCase(context.getArgument(0)))
            return Collections.emptyList();
		if (context.getArgumentCount() == 2 && ("give".equalsIgnoreCase(context.getArgument(0))
				|| "take".equalsIgnoreCase(context.getArgument(0)) || "set".equalsIgnoreCase(context.getArgument(0))
				|| "reset".equalsIgnoreCase(context.getArgument(0)))) {
			List<String> names = new ArrayList<>();
			for (Player player : Bukkit.getOnlinePlayers())
				names.add(player.getName());
			for (String known : economy.getHistoryRepository().loadKnownAccounts().values())
				if (!names.contains(known))
					names.add(known);
			return names;
		}
		return Collections.emptyList();
	}

	private List<String> asList(String... values) {
		List<String> result = new ArrayList<>();
		Collections.addAll(result, values);
		return result;
	}

	private static final class PendingConfirmation {
		private final String fingerprint;
		private final long expiresAt;

		private PendingConfirmation(String fingerprint, long expiresAt) {
			this.fingerprint = fingerprint;
			this.expiresAt = expiresAt;
		}
	}
}
