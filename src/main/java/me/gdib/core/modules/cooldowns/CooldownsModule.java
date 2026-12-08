package me.gdib.core.modules.cooldowns;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.event.EventBus;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig;
import me.gdib.core.modules.cooldowns.service.CooldownService;

/** Loads cooldown definitions and owns the shared cooldown timer engine. */
public final class CooldownsModule extends AbstractModule {

    private static final long EXPIRATION_SWEEP_TICKS = 2L;

    private CooldownsConfig configuration;
    private CooldownService cooldownService;
    private int expirationTaskId = -1;

    public CooldownsModule() {
        super(new ModuleDescriptor("cooldowns", "Shared cooldown and warmup timer engine.",
                java.util.List.of(), true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        Objects.requireNonNull(context, "ModuleContext cannot be null");
        context.getPlugin().getLogger().info("Loading Cooldowns configuration...");

        FileConfiguration yaml = context.getModuleConfig().getConfig();
        configuration = CooldownsConfig.load(yaml,
                message -> context.getPlugin().getLogger().warning(message));

        cooldownService = new CooldownService(
                configuration,
                context.getService(EventBus.class),
                context.getPlugin().getLogger());

        // One shared sweep task for every player's active timers. Remaining time
        // is calculated from monotonic timestamps, never decremented per tick.
        expirationTaskId = context.runTimer(
                () -> {
                    if (cooldownService != null) cooldownService.expireDue();
                },
                EXPIRATION_SWEEP_TICKS,
                EXPIRATION_SWEEP_TICKS);

        context.getPlugin().getLogger().info("Cooldowns configuration loaded. Definitions: "
                + configuration.getCooldowns().size());
        context.getPlugin().getLogger().info("Cooldown timer engine initialized successfully.");
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (expirationTaskId >= 0) {
            context.cancelTask(expirationTaskId);
            expirationTaskId = -1;
        }
        if (cooldownService != null) {
            cooldownService.shutdown();
            cooldownService = null;
        }
        configuration = null;
    }

    public CooldownsConfig getConfiguration() {
        return configuration;
    }

    /** Returns null when the Cooldowns module is not enabled. */
    public CooldownService getCooldownService() {
        return cooldownService;
    }
}
