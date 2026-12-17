package me.gdib.core.economy;

import java.util.UUID;
import java.util.Collections;
import java.util.List;
import me.gdib.core.economy.model.EconomyAccountEntry;

/** Shared economy abstraction. Modules must use this service instead of Vault directly. */
public interface EconomyService {
    boolean isAvailable();
    String getProviderName();
    boolean hasAccount(UUID playerId);
    boolean createAccount(UUID playerId);
    double getBalance(UUID playerId);
    String format(double amount);
    int getFractionalDigits();
    EconomyResult deposit(UUID playerId, double amount);
    EconomyResult withdraw(UUID playerId, double amount);

    /**
     * Returns the richest accounts known to gdibCore.
     * External providers such as Vault do not expose a universal account-list API.
     */
    default List<EconomyAccountEntry> getTopBalances(int limit) {
        return Collections.emptyList();
    }
}
