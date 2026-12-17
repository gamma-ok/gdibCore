package me.gdib.core.economy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import me.gdib.core.common.storage.StorageManager;

/** Persistent economy owned by gdibCore. All balance changes are serialized in-process. */
public final class InternalEconomyProvider implements EconomyService {
    private static final String ACCOUNT_PREFIX = "economy.account.";
    private static final int SCALE = 2;

    private final StorageManager storage;
    private final Map<UUID, Account> accounts = new LinkedHashMap<>();

    public InternalEconomyProvider(StorageManager storage) {
        if (storage == null) throw new IllegalArgumentException("StorageManager cannot be null");
        this.storage = storage;
        Map<String, String> stored = storage.loadAll(ACCOUNT_PREFIX).join();
        for (Map.Entry<String, String> entry : stored.entrySet()) {
            try {
                UUID id = UUID.fromString(entry.getKey().substring(ACCOUNT_PREFIX.length()));
                String[] parts = entry.getValue().split("\\|", 2);
                BigDecimal balance = new BigDecimal(parts[0]).setScale(SCALE, RoundingMode.UNNECESSARY);
                String name = parts.length > 1 ? new String(Base64.getDecoder().decode(parts[1]), StandardCharsets.UTF_8) : id.toString();
                if (balance.signum() >= 0) accounts.put(id, new Account(name, balance));
            } catch (RuntimeException ignored) {
                // Ignore malformed account records without preventing the rest of the plugin from loading.
            }
        }
    }

    @Override public boolean isAvailable() { return !storage.isClosed(); }
    @Override public String getProviderName() { return "gdibCore Internal Economy"; }
    @Override public synchronized boolean hasAccount(UUID id) { return id != null && accounts.containsKey(id); }

    @Override public synchronized boolean createAccount(UUID id) {
        if (id == null || storage.isClosed()) return false;
        if (accounts.containsKey(id)) return true;
        Account account = new Account(id.toString(), BigDecimal.ZERO.setScale(SCALE));
        try { persistAccount(id, account); }
        catch (RuntimeException exception) { return false; }
        accounts.put(id, account);
        return true;
    }

    public synchronized boolean createAccount(UUID id, String name) {
        if (id == null || storage.isClosed()) return false;
        Account existing = accounts.get(id);
        if (existing != null) {
            if (name != null && !name.trim().isEmpty() && !name.equals(existing.name)) {
                Account updated = new Account(name, existing.balance);
                try { persistAccount(id, updated); }
                catch (RuntimeException exception) { return false; }
                accounts.put(id, updated);
            }
            return true;
        }
        Account account = new Account(name == null ? id.toString() : name, BigDecimal.ZERO.setScale(SCALE));
        try { persistAccount(id, account); }
        catch (RuntimeException exception) { return false; }
        accounts.put(id, account);
        return true;
    }

    @Override public synchronized double getBalance(UUID id) {
        Account account = accounts.get(id);
        return account == null ? 0.0D : account.balance.doubleValue();
    }

    @Override public String format(double amount) {
        if (!Double.isFinite(amount)) amount = 0.0D;
        return "$" + BigDecimal.valueOf(amount).setScale(SCALE, RoundingMode.HALF_UP).toPlainString();
    }

    @Override public int getFractionalDigits() { return SCALE; }

    @Override public synchronized EconomyResult deposit(UUID id, double amount) {
        if (!validAmount(amount)) return result(EconomyResult.Status.INVALID_AMOUNT, amount, 0, "Invalid amount");
        if (storage.isClosed()) return result(EconomyResult.Status.UNAVAILABLE, amount, 0, "Storage unavailable");
        Account account = accounts.get(id);
        if (account == null) return result(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0, "Account not found");
        BigDecimal value = BigDecimal.valueOf(amount).setScale(SCALE, RoundingMode.UNNECESSARY);
        BigDecimal next = account.balance.add(value);
        Account updated = new Account(account.name, next);
        try { persistAccount(id, updated); }
        catch (RuntimeException exception) { return result(EconomyResult.Status.PROVIDER_FAILURE, amount, account.balance.doubleValue(), "Could not persist account balance"); }
        accounts.put(id, updated);
        return result(EconomyResult.Status.SUCCESS, amount, next.doubleValue(), "");
    }

    @Override public synchronized EconomyResult withdraw(UUID id, double amount) {
        if (!validAmount(amount)) return result(EconomyResult.Status.INVALID_AMOUNT, amount, 0, "Invalid amount");
        if (storage.isClosed()) return result(EconomyResult.Status.UNAVAILABLE, amount, 0, "Storage unavailable");
        Account account = accounts.get(id);
        if (account == null) return result(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0, "Account not found");
        BigDecimal value = BigDecimal.valueOf(amount).setScale(SCALE, RoundingMode.UNNECESSARY);
        if (account.balance.compareTo(value) < 0) return result(EconomyResult.Status.INSUFFICIENT_FUNDS, amount, account.balance.doubleValue(), "Insufficient funds");
        BigDecimal next = account.balance.subtract(value);
        Account updated = new Account(account.name, next);
        try { persistAccount(id, updated); }
        catch (RuntimeException exception) { return result(EconomyResult.Status.PROVIDER_FAILURE, amount, account.balance.doubleValue(), "Could not persist account balance"); }
        accounts.put(id, updated);
        return result(EconomyResult.Status.SUCCESS, amount, next.doubleValue(), "");
    }

    public synchronized Map<UUID, String> getAccountNames() {
        Map<UUID, String> result = new LinkedHashMap<>();
        for (Map.Entry<UUID, Account> entry : accounts.entrySet()) result.put(entry.getKey(), entry.getValue().name);
        return Collections.unmodifiableMap(result);
    }

    public synchronized Map<UUID, Double> getBalances() {
        Map<UUID, Double> result = new LinkedHashMap<>();
        for (Map.Entry<UUID, Account> entry : accounts.entrySet()) result.put(entry.getKey(), entry.getValue().balance.doubleValue());
        return Collections.unmodifiableMap(result);
    }

    private void persistAccount(UUID id, Account account) {
        String encodedName = Base64.getEncoder().encodeToString(account.name.getBytes(StandardCharsets.UTF_8));
        await(storage.save(ACCOUNT_PREFIX + id, account.balance.toPlainString() + "|" + encodedName));
    }

    private static void await(java.util.concurrent.CompletableFuture<Void> future) {
        try { future.join(); } catch (CompletionException exception) { throw exception; }
    }
    private static boolean validAmount(double amount) { return Double.isFinite(amount) && amount > 0 && BigDecimal.valueOf(amount).scale() <= SCALE; }
    private static EconomyResult result(EconomyResult.Status status, double amount, double balance, String message) { return EconomyResult.of(status, amount, balance, message); }

    private static final class Account {
        private final String name;
        private final BigDecimal balance;
        private Account(String name, BigDecimal balance) { this.name = name; this.balance = balance; }
    }
}
