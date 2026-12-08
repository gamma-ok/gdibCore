package me.gdib.core.modules.cooldowns.event;

import me.gdib.core.modules.cooldowns.model.CooldownInstance;

public final class CooldownRenewedEvent {
    private final CooldownInstance previous;
    private final CooldownInstance current;
    public CooldownRenewedEvent(CooldownInstance previous, CooldownInstance current) {
        if (previous == null || current == null) throw new IllegalArgumentException("Instances cannot be null");
        this.previous = previous;
        this.current = current;
    }
    public CooldownInstance getPrevious() { return previous; }
    public CooldownInstance getCurrent() { return current; }
}
