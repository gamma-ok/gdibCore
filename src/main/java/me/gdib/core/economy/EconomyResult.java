package me.gdib.core.economy;

/** Immutable outcome of an economy operation. */
public final class EconomyResult {
    public enum Status { SUCCESS, UNAVAILABLE, INVALID_AMOUNT, ACCOUNT_NOT_FOUND, INSUFFICIENT_FUNDS, PROVIDER_FAILURE }

    private final Status status;
    private final double amount;
    private final double balance;
    private final String message;

    private EconomyResult(Status status, double amount, double balance, String message) {
        this.status = status;
        this.amount = amount;
        this.balance = balance;
        this.message = message == null ? "" : message;
    }

    public static EconomyResult of(Status status, double amount, double balance, String message) {
        return new EconomyResult(status, amount, balance, message);
    }
    public boolean isSuccess() { return status == Status.SUCCESS; }
    public Status getStatus() { return status; }
    public double getAmount() { return amount; }
    public double getBalance() { return balance; }
    public String getMessage() { return message; }
}
