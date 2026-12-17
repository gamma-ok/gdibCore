package me.gdib.core.economy.vault;

import java.util.UUID;

import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.economy.EconomyResult;
import me.gdib.core.economy.EconomyService;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;

/** Adapter between gdibCore's economy contract and the active Vault provider. */
public final class VaultEconomyProvider implements EconomyService {
    private final JavaPlugin plugin;
    private final Economy economy;

    public VaultEconomyProvider(JavaPlugin plugin) {
        if (plugin == null) throw new IllegalArgumentException("Plugin cannot be null");
        this.plugin = plugin;
        RegisteredServiceProvider<Economy> registration = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        this.economy = registration == null ? null : registration.getProvider();
    }

    @Override public boolean isAvailable() { return economy != null; }
    @Override public String getProviderName() { return economy == null ? "Unavailable" : economy.getName(); }

    private OfflinePlayer player(UUID id) {
        if (id == null) throw new IllegalArgumentException("Player UUID cannot be null");
        return plugin.getServer().getOfflinePlayer(id);
    }

    @Override public boolean hasAccount(UUID id) {
        return economy != null && economy.hasAccount(player(id));
    }

    @Override public boolean createAccount(UUID id) {
        if (economy == null || id == null) return false;
        OfflinePlayer account = player(id);
        return economy.hasAccount(account) || economy.createPlayerAccount(account);
    }

    @Override public double getBalance(UUID id) {
        if (economy == null || !hasAccount(id)) return 0.0D;
        double balance = economy.getBalance(player(id));
        return Double.isFinite(balance) && balance >= 0.0D ? balance : 0.0D;
    }

    @Override public String format(double amount) {
        if (economy == null) return Double.toString(amount);
        return economy.format(amount);
    }

    @Override public int getFractionalDigits() {
        return economy == null ? 2 : economy.fractionalDigits();
    }

    @Override public EconomyResult deposit(UUID id, double amount) {
        if (economy == null) return result(EconomyResult.Status.UNAVAILABLE, amount, 0.0D, "Economy provider unavailable");
        if (!validAmount(amount)) return result(EconomyResult.Status.INVALID_AMOUNT, amount, 0.0D, "Amount must be finite and greater than zero");
        OfflinePlayer account = player(id);
        if (!economy.hasAccount(account) && !economy.createPlayerAccount(account)) return result(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0.0D, "Account does not exist");
        EconomyResponse response = economy.depositPlayer(account, amount);
        return translate(response, amount);
    }

    @Override public EconomyResult withdraw(UUID id, double amount) {
        if (economy == null) return result(EconomyResult.Status.UNAVAILABLE, amount, 0.0D, "Economy provider unavailable");
        if (!validAmount(amount)) return result(EconomyResult.Status.INVALID_AMOUNT, amount, 0.0D, "Amount must be finite and greater than zero");
        OfflinePlayer account = player(id);
        if (!economy.hasAccount(account)) return result(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0.0D, "Account does not exist");
        if (!economy.has(account, amount)) return result(EconomyResult.Status.INSUFFICIENT_FUNDS, amount, economy.getBalance(account), "Insufficient funds");
        EconomyResponse response = economy.withdrawPlayer(account, amount);
        return translate(response, amount);
    }

    private EconomyResult translate(EconomyResponse response, double amount) {
        if (response == null) return result(EconomyResult.Status.PROVIDER_FAILURE, amount, 0.0D, "Provider returned no response");
        EconomyResult.Status status = response.transactionSuccess() ? EconomyResult.Status.SUCCESS
                : EconomyResult.Status.PROVIDER_FAILURE;
        return result(status, amount, response.balance, response.errorMessage);
    }

    private static boolean validAmount(double amount) { return Double.isFinite(amount) && amount > 0.0D; }
    private static EconomyResult result(EconomyResult.Status status, double amount, double balance, String message) {
        return EconomyResult.of(status, amount, balance, message);
    }
}
