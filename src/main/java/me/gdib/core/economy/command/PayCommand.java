package me.gdib.core.economy.command;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.economy.EconomyResult;
import me.gdib.core.economy.EconomyService;

/** Transfers money between online players with an explicit repeat-command confirmation. */
public final class PayCommand implements CoreCommand, Listener {
    private final JavaPlugin plugin;
    private final EconomyService economy;
    private final MessageManager messages;
    private final CoreConfig coreConfig;
    private final Map<UUID, PendingTransfer> pendingTransfers = new HashMap<>();

    private static final class PendingTransfer {
        private final UUID targetId;
        private final String targetName;
        private final BigDecimal amount;
        private final String fingerprint;
        private final long expiresAt;
        private PendingTransfer(UUID targetId, String targetName, BigDecimal amount, String fingerprint, long expiresAt) {
            this.targetId = targetId;
            this.targetName = targetName;
            this.amount = amount;
            this.fingerprint = fingerprint;
            this.expiresAt = expiresAt;
        }
    }

    public PayCommand(JavaPlugin plugin, EconomyService economy, MessageManager messages, CoreConfig coreConfig) {
        this.plugin = plugin;
        this.economy = economy;
        this.messages = messages;
        this.coreConfig = coreConfig;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override public String getName() { return "pay"; }
    @Override public String getDescription() { return "Transfer money to another online player."; }
    @Override public String getUsage() { return "§cUsage: /pay <player> <amount>"; }

    @Override public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (!(sender instanceof Player)) { sender.sendMessage(messages.get("general.player-only")); return CommandResult.SUCCESS; }
        if (!sender.hasPermission("gdib.command.pay")) return CommandResult.NO_PERMISSION;
        if (context.getArgumentCount() != 2) return CommandResult.USAGE_ERROR;
        if (!economy.isAvailable()) { sender.sendMessage(messages.get("economy.unavailable")); return CommandResult.SUCCESS; }

        Player payer = (Player) sender;
        Player target = Bukkit.getPlayerExact(context.getArgument(0));
        if (target == null) {
            sender.sendMessage(messages.get("general.player-not-found", Collections.singletonMap("player", context.getArgument(0))));
            return CommandResult.SUCCESS;
        }
        if (payer.getUniqueId().equals(target.getUniqueId())) {
            pendingTransfers.remove(payer.getUniqueId());
            sender.sendMessage(messages.get("economy.pay.self"));
            return CommandResult.SUCCESS;
        }

        final BigDecimal amount;
        try { amount = new BigDecimal(context.getArgument(1)); }
        catch (NumberFormatException ex) { sender.sendMessage(messages.get("economy.invalid-amount")); return CommandResult.SUCCESS; }
        int providerDigits = economy.getFractionalDigits();
        int digits = providerDigits < 0 ? 8 : Math.min(8, providerDigits);
        if (amount.signum() <= 0 || amount.scale() > digits || !Double.isFinite(amount.doubleValue())) {
            sender.sendMessage(messages.get("economy.invalid-amount"));
            return CommandResult.SUCCESS;
        }
        BigDecimal normalized = amount.setScale(digits, RoundingMode.UNNECESSARY);
        String fingerprint = target.getUniqueId() + ":" + normalized.stripTrailingZeros().toPlainString();
        UUID payerId = payer.getUniqueId();
        PendingTransfer pending = pendingTransfers.get(payerId);
        long now = System.currentTimeMillis();

        if (pending != null && now >= pending.expiresAt) {
            pendingTransfers.remove(payerId);
            pending = null;
            sender.sendMessage(messages.get("general.confirmation-expired"));
        }

        if (!coreConfig.isPayConfirmationRequired()) {
            // Execute immediately when confirmation is disabled in config.
            pendingTransfers.remove(payerId);
            pending = new PendingTransfer(target.getUniqueId(), target.getName(), normalized, fingerprint, Long.MAX_VALUE);
        } else if (pending == null || !pending.fingerprint.equals(fingerprint)) {
            beginConfirmation(payer, target, normalized, fingerprint);
            return CommandResult.SUCCESS;
        }

        pendingTransfers.remove(payerId);
        // Resolve the target again at confirmation time; never pay a stale/offline session.
        Player confirmedTarget = Bukkit.getPlayer(pending.targetId);
        if (confirmedTarget == null || !confirmedTarget.isOnline()) {
            sender.sendMessage(messages.get("general.player-not-found", Collections.singletonMap("player", pending.targetName)));
            return CommandResult.SUCCESS;
        }
        if (!economy.isAvailable()) { sender.sendMessage(messages.get("economy.unavailable")); return CommandResult.SUCCESS; }

        double value = pending.amount.doubleValue();
        EconomyResult transfer;
        if (economy instanceof me.gdib.core.economy.EconomyManager) {
            transfer = ((me.gdib.core.economy.EconomyManager) economy).transfer(
                    payerId, payer.getName(), confirmedTarget.getUniqueId(), confirmedTarget.getName(), value);
        } else {
            if (!economy.hasAccount(payerId)) {
                sender.sendMessage(messages.get("economy.account-not-found", Collections.singletonMap("player", payer.getName())));
                return CommandResult.SUCCESS;
            }
            EconomyResult withdrawal = economy.withdraw(payerId, value);
            if (!withdrawal.isSuccess()) {
                sender.sendMessage(messages.get(withdrawal.getStatus() == EconomyResult.Status.INSUFFICIENT_FUNDS ? "economy.insufficient-funds" : "economy.transaction-failed"));
                return CommandResult.SUCCESS;
            }
            if (!economy.hasAccount(confirmedTarget.getUniqueId()) && !economy.createAccount(confirmedTarget.getUniqueId())) {
                EconomyResult refund = economy.deposit(payerId, value);
                sender.sendMessage(messages.get(refund.isSuccess() ? "economy.pay.refunded" : "economy.pay.refund-failed", Collections.singletonMap("player", confirmedTarget.getName())));
                return CommandResult.SUCCESS;
            }
            transfer = economy.deposit(confirmedTarget.getUniqueId(), value);
            if (!transfer.isSuccess()) {
                EconomyResult refund = economy.deposit(payerId, value);
                sender.sendMessage(messages.get(refund.isSuccess() ? "economy.pay.refunded" : "economy.pay.refund-failed", Collections.singletonMap("player", confirmedTarget.getName())));
                return CommandResult.SUCCESS;
            }
        }

        if (!transfer.isSuccess()) {
            if (transfer.getStatus() == EconomyResult.Status.INSUFFICIENT_FUNDS) {
                sender.sendMessage(messages.get("economy.insufficient-funds"));
            } else if (transfer.getStatus() == EconomyResult.Status.ACCOUNT_NOT_FOUND) {
                sender.sendMessage(messages.get("economy.account-not-found", Collections.singletonMap("player", payer.getName())));
            } else if ("Transfer refunded".equals(transfer.getMessage())) {
                sender.sendMessage(messages.get("economy.pay.refunded", Collections.singletonMap("player", confirmedTarget.getName())));
            } else if ("Transfer and refund failed".equals(transfer.getMessage())) {
                sender.sendMessage(messages.get("economy.pay.refund-failed", Collections.singletonMap("player", confirmedTarget.getName())));
            } else {
                sender.sendMessage(messages.get("economy.transaction-failed"));
            }
            return CommandResult.SUCCESS;
        }

        Map<String, String> values = new HashMap<>();
        values.put("player", confirmedTarget.getName());
        values.put("amount", economy.format(value));
        sender.sendMessage(messages.get("economy.pay.sent", values));
        values.put("player", payer.getName());
        confirmedTarget.sendMessage(messages.get("economy.pay.received", values));
        return CommandResult.SUCCESS;
    }

    private void beginConfirmation(Player payer, Player target, BigDecimal amount, String fingerprint) {
        int timeout = coreConfig.getConfirmationTimeoutSeconds();
        long deadline = System.currentTimeMillis() + timeout * 1000L;
        PendingTransfer pending = new PendingTransfer(target.getUniqueId(), target.getName(), amount, fingerprint, deadline);
        pendingTransfers.put(payer.getUniqueId(), pending);
        Map<String, String> values = new HashMap<>();
        values.put("seconds", Integer.toString(timeout));
        values.put("action", "/pay " + target.getName() + " " + amount.stripTrailingZeros().toPlainString());
        payer.sendMessage(messages.get("general.confirmation-required", values));
        scheduleExpiration(payer, pending);
    }

    private void scheduleExpiration(final Player payer, final PendingTransfer pending) {
        if (pendingTransfers.get(payer.getUniqueId()) != pending) return;
        long remaining = pending.expiresAt - System.currentTimeMillis();
        long ticks = Math.max(1L, (Math.max(0L, remaining) + 49L) / 50L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (pendingTransfers.get(payer.getUniqueId()) != pending) return;
            if (System.currentTimeMillis() < pending.expiresAt) {
                scheduleExpiration(payer, pending);
                return;
            }
            pendingTransfers.remove(payer.getUniqueId());
            if (payer.isOnline()) payer.sendMessage(messages.get("general.confirmation-expired"));
        }, ticks);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { pendingTransfers.remove(event.getPlayer().getUniqueId()); }

    @Override public java.util.List<String> tabComplete(CommandContext context) {
        if (context.getArgumentCount() == 1) {
            java.util.List<String> names = new java.util.ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
            return names;
        }
        return java.util.Collections.emptyList();
    }
}
