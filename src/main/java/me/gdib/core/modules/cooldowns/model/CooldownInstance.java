package me.gdib.core.modules.cooldowns.model;

import java.util.UUID;

/**
 * Immutable snapshot of one active player cooldown.
 * Time values use System.nanoTime() and are meaningful only within this JVM.
 */
public final class CooldownInstance {

    private final UUID playerId;
    private final String cooldownId;
    private final long durationNanos;
    private final long startedAtNanos;
    private final long expiresAtNanos;
    private final long sequence;

    public CooldownInstance(UUID playerId, String cooldownId, long durationNanos,
            long startedAtNanos, long expiresAtNanos, long sequence) {
        if (playerId == null) throw new IllegalArgumentException("Player UUID cannot be null");
        if (cooldownId == null || cooldownId.trim().isEmpty())
            throw new IllegalArgumentException("Cooldown ID cannot be empty");
        if (durationNanos <= 0L) throw new IllegalArgumentException("Duration must be positive");
        this.playerId = playerId;
        this.cooldownId = cooldownId;
        this.durationNanos = durationNanos;
        this.startedAtNanos = startedAtNanos;
        this.expiresAtNanos = expiresAtNanos;
        this.sequence = sequence;
    }

    public UUID getPlayerId() { return playerId; }
    public String getCooldownId() { return cooldownId; }
    public long getDurationNanos() { return durationNanos; }
    public long getStartedAtNanos() { return startedAtNanos; }
    public long getExpiresAtNanos() { return expiresAtNanos; }
    public long getSequence() { return sequence; }

    public long getRemainingNanos() {
        long remaining = expiresAtNanos - System.nanoTime();
        return Math.max(0L, remaining);
    }

    /** Remaining whole seconds, rounded upward while any time remains. */
    public long getRemainingSeconds() {
        long nanos = getRemainingNanos();
        if (nanos <= 0L) return 0L;
        long seconds = nanos / 1_000_000_000L;
        return nanos % 1_000_000_000L == 0L ? seconds : seconds + 1L;
    }

    public boolean isExpired() {
        return expiresAtNanos - System.nanoTime() <= 0L;
    }
}
