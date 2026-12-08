package me.gdib.core.modules.cooldowns.model;

/** Result of attempting to start or renew a cooldown. */
public final class CooldownResult {

    public enum Status {
        STARTED,
        RENEWED,
        IMMEDIATE,
        UNKNOWN_COOLDOWN,
        DISABLED
    }

    private final Status status;
    private final CooldownInstance instance;

    private CooldownResult(Status status, CooldownInstance instance) {
        this.status = status;
        this.instance = instance;
    }

    public static CooldownResult of(Status status, CooldownInstance instance) {
        return new CooldownResult(status, instance);
    }

    public Status getStatus() { return status; }
    public CooldownInstance getInstance() { return instance; }
    public boolean isActive() { return instance != null; }
}
