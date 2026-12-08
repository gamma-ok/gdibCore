package me.gdib.core.modules.cooldowns.model;

/** Why an active cooldown instance stopped being active. */
public enum CooldownEndReason {
    EXPIRED,
    CANCELLED_MANUAL,
    REPLACED,
    MODULE_DISABLED
}
