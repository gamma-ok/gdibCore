package me.gdib.core.modules.cooldowns.event;

import me.gdib.core.modules.cooldowns.model.CooldownEndReason;
import me.gdib.core.modules.cooldowns.model.CooldownInstance;

public final class CooldownEndedEvent {
    private final CooldownInstance instance;
    private final CooldownEndReason reason;
    public CooldownEndedEvent(CooldownInstance instance, CooldownEndReason reason) {
        if (instance == null || reason == null) throw new IllegalArgumentException("Instance and reason are required");
        this.instance = instance;
        this.reason = reason;
    }
    public CooldownInstance getInstance() { return instance; }
    public CooldownEndReason getReason() { return reason; }
}
