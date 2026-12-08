package me.gdib.core.modules.spawn;

import java.util.List;
import java.util.function.Consumer;

import org.bukkit.event.HandlerList;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.event.EventBus;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.cooldowns.CooldownsModule;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.service.CooldownService;
import me.gdib.core.modules.spawn.command.SetSpawnCommand;
import me.gdib.core.modules.spawn.command.SpawnCommand;
import me.gdib.core.modules.spawn.config.SpawnConfig;
import me.gdib.core.modules.spawn.data.SpawnLocationStore;
import me.gdib.core.modules.spawn.service.SpawnService;

/** Spawn commands, location persistence and warmup integration. */
public final class SpawnModule extends AbstractModule {
    private SpawnLocationStore locationStore;
    private SpawnService spawnService;
    private Consumer<CooldownEndedEvent> cooldownEndedListener;

    public SpawnModule() {
        super(new ModuleDescriptor("spawn", "Spawn location and teleportation system.", List.of("cooldowns"), true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        ConfigManager configs = context.getService(ConfigManager.class);
        SpawnConfig configuration = SpawnConfig.load(context.getService(me.gdib.core.common.config.CoreConfig.class)
                .getConfiguration());
        locationStore = new SpawnLocationStore(configs);

        CooldownsModule cooldownsModule = (CooldownsModule) context.getModuleManager()
                .getModule("cooldowns").orElseThrow(() -> new IllegalStateException("Cooldowns module is missing"));
        CooldownService cooldownService = cooldownsModule.getCooldownService();
        if (cooldownService == null) throw new IllegalStateException("Cooldowns service is unavailable");

        MessageManager messages = context.getService(MessageManager.class);
        CombatService combatService = context.getOptionalService(CombatService.class).orElse(null);
        spawnService = new SpawnService(locationStore, configuration, cooldownService, messages, combatService, context.getPlugin());
        context.getPlugin().getServer().getPluginManager().registerEvents(spawnService, context.getPlugin());

        cooldownEndedListener = spawnService::onCooldownEnded;
        context.subscribe(CooldownEndedEvent.class, cooldownEndedListener);

        context.registerService(SpawnService.class, spawnService);
        context.registerCommand(new SpawnCommand(spawnService, messages));
        context.registerCommand(new SetSpawnCommand(spawnService, messages));

        context.getPlugin().getLogger().info("Spawn module initialized. Spawn location: "
                + (locationStore.isSet() ? (locationStore.isWorldAvailable() ? "configured" : "world unavailable") : "not set"));
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (spawnService != null) {
            HandlerList.unregisterAll(spawnService);
            spawnService.shutdown();
            context.unregisterService(SpawnService.class);
            spawnService = null;
        }
        if (locationStore != null) {
            locationStore.unload();
            locationStore = null;
        }
        cooldownEndedListener = null;
    }
}
