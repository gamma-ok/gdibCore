package me.gdib.core.economy.model;

import java.util.UUID;

/** A player account known to gdibCore; balance is resolved from the active provider. */
public final class EconomyAccountEntry {
    private final UUID uniqueId;
    private final String name;
    private final double balance;

    public EconomyAccountEntry(UUID uniqueId, String name, double balance) {
        this.uniqueId = uniqueId;
        this.name = name == null || name.trim().isEmpty() ? uniqueId.toString() : name;
        this.balance = balance;
    }

    public UUID getUniqueId() { return uniqueId; }
    public String getName() { return name; }
    public double getBalance() { return balance; }
}
