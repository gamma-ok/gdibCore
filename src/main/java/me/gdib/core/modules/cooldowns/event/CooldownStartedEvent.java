package me.gdib.core.modules.cooldowns.event;

import me.gdib.core.modules.cooldowns.model.CooldownInstance;

public final class CooldownStartedEvent {
    private final CooldownInstance instance;
    public CooldownStartedEvent(CooldownInstance instance) {
        if (instance == null) throw new IllegalArgumentException("Cooldown instance cannot be null");
        this.instance = instance;
    }
    public CooldownInstance getInstance() { return instance; }
}
