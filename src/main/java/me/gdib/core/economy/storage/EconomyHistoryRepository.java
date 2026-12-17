package me.gdib.core.economy.storage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.logging.Logger;

import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.economy.model.EconomyAccountEntry;

/** Persists known player accounts and gdibCore-originated economy transactions. */
public final class EconomyHistoryRepository {
    private static final String ACCOUNT_PREFIX = "economy:known:";
    private static final String TRANSACTION_PREFIX = "economy:transaction:";
    private final StorageManager storage;
    private final Logger logger;

    public EconomyHistoryRepository(StorageManager storage, Logger logger) {
        if (storage == null) throw new IllegalArgumentException("StorageManager cannot be null");
        this.storage = storage;
        this.logger = logger;
    }

    public void rememberAccount(UUID id, String name) {
        if (id == null || storage.isClosed()) return;
        String safeName = name == null || name.trim().isEmpty() ? id.toString() : name;
        try { await(storage.save(ACCOUNT_PREFIX + id, encode(safeName))); }
        catch (RuntimeException exception) { logger.warning("[Economy] Could not persist known account " + id + ": " + exception.getMessage()); }
    }

    public Map<UUID, String> loadKnownAccounts() {
        if (storage.isClosed()) return Collections.emptyMap();
        Map<UUID, String> result = new LinkedHashMap<>();
        try {
            for (Map.Entry<String, String> row : storage.loadAll(ACCOUNT_PREFIX).join().entrySet()) {
                try { result.put(UUID.fromString(row.getKey().substring(ACCOUNT_PREFIX.length())), decode(row.getValue())); }
                catch (RuntimeException exception) { logger.warning("[Economy] Skipping malformed known-account record: " + row.getKey()); }
            }
        } catch (RuntimeException exception) { logger.warning("[Economy] Could not load known accounts: " + exception.getMessage()); }
        return result;
    }

    public void record(String type, UUID actor, UUID counterparty, double amount, double resultingBalance) {
        if (storage.isClosed()) return;
        long timestamp = System.currentTimeMillis();
        String key = TRANSACTION_PREFIX + String.format(java.util.Locale.ROOT, "%013d", timestamp) + ":" + UUID.randomUUID();
        String value = type + "|" + (actor == null ? "" : actor.toString()) + "|"
                + (counterparty == null ? "" : counterparty.toString()) + "|" + Double.toString(amount)
                + "|" + Double.toString(resultingBalance) + "|" + timestamp;
        try { await(storage.save(key, value)); }
        catch (RuntimeException exception) { logger.warning("[Economy] Transaction succeeded but its history record could not be saved: " + exception.getMessage()); }
    }

    public List<TransactionRecord> loadRecentTransactions(int limit) {
        if (storage.isClosed() || limit <= 0) return Collections.emptyList();
        List<TransactionRecord> result = new ArrayList<>();
        try {
            for (Map.Entry<String, String> row : storage.loadAll(TRANSACTION_PREFIX).join().entrySet()) {
                try {
                    String[] parts = row.getValue().split("\\|", -1);
                    result.add(new TransactionRecord(parts[0], uuid(parts[1]), uuid(parts[2]),
                            Double.parseDouble(parts[3]), Double.parseDouble(parts[4]), Long.parseLong(parts[5])));
                } catch (RuntimeException exception) { logger.warning("[Economy] Skipping malformed transaction record: " + row.getKey()); }
            }
        } catch (RuntimeException exception) { logger.warning("[Economy] Could not load transaction history: " + exception.getMessage()); }
        result.sort(Comparator.comparingLong(TransactionRecord::getTimestamp).reversed());
        if (result.size() > limit) return new ArrayList<>(result.subList(0, limit));
        return result;
    }


    public UUID findKnownAccount(String playerName) {
        if (playerName == null) return null;
        for (Map.Entry<UUID, String> entry : loadKnownAccounts().entrySet()) {
            if (playerName.equalsIgnoreCase(entry.getValue())) return entry.getKey();
        }
        return null;
    }

    public String getKnownAccountName(UUID id) {
        if (id == null) return null;
        return loadKnownAccounts().get(id);
    }

    public List<TransactionRecord> loadTransactions(UUID playerId, int limit) {
        if (playerId == null || limit <= 0) return Collections.emptyList();
        List<TransactionRecord> matches = new ArrayList<>();
        for (TransactionRecord record : loadRecentTransactions(Integer.MAX_VALUE)) {
            if (playerId.equals(record.getActor()) || playerId.equals(record.getCounterparty())) matches.add(record);
        }
        if (matches.size() > limit) return new ArrayList<>(matches.subList(0, limit));
        return matches;
    }

    private static UUID uuid(String value) { return value == null || value.isEmpty() ? null : UUID.fromString(value); }
    private static String encode(String value) { return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)); }
    private static String decode(String value) { return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8); }
    private static void await(java.util.concurrent.CompletableFuture<Void> future) { try { future.join(); } catch (CompletionException exception) { throw exception; } }

    public static final class TransactionRecord {
        private final String type; private final UUID actor; private final UUID counterparty;
        private final double amount; private final double resultingBalance; private final long timestamp;
        public TransactionRecord(String type, UUID actor, UUID counterparty, double amount, double resultingBalance, long timestamp) {
            this.type = type; this.actor = actor; this.counterparty = counterparty; this.amount = amount; this.resultingBalance = resultingBalance; this.timestamp = timestamp;
        }
        public String getType() { return type; }
        public UUID getActor() { return actor; }
        public UUID getCounterparty() { return counterparty; }
        public double getAmount() { return amount; }
        public double getResultingBalance() { return resultingBalance; }
        public long getTimestamp() { return timestamp; }
    }
}
