package me.gdib.core.modules.spawn;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.function.Consumer;

import org.bukkit.event.HandlerList;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.cooldowns.CooldownsModule;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.service.CooldownService;
import me.gdib.core.modules.spawn.command.SetExitCommand;
import me.gdib.core.modules.spawn.command.SetSpawnCommand;
import me.gdib.core.modules.spawn.command.SpawnCommand;
import me.gdib.core.modules.spawn.command.SpawnsHelpCommand;
import me.gdib.core.modules.spawn.config.SpawnConfig;
import me.gdib.core.modules.spawn.data.SpawnLocationStore;
import me.gdib.core.modules.spawn.service.SpawnService;

/** Dimension spawn points, exit destinations and the existing /spawn flow. */
public final class SpawnModule extends AbstractModule {
    private SpawnLocationStore locationStore;
    private SpawnService spawnService;
    private Consumer<CooldownEndedEvent> cooldownEndedListener;

    public SpawnModule() {
        super(new ModuleDescriptor("spawns", "Dimension spawn and portal exit system.", List.of("cooldowns"), true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        CoreConfig coreConfig = context.getService(CoreConfig.class);
        ConfigManager configs = context.getService(ConfigManager.class);
        SpawnConfig configuration = SpawnConfig.load(coreConfig.getConfiguration());
        migrateLegacyMessages(configs);
        locationStore = new SpawnLocationStore(configs);

        Set<String> allowedWorlds = new LinkedHashSet<>();
        for (String world : coreConfig.getConfiguration().getStringList("worlds.allowed-worlds")) {
            if (world != null && !world.trim().isEmpty()) {
                allowedWorlds.add(world.trim().toLowerCase(Locale.ROOT));
            }
        }

        CooldownsModule cooldownsModule = (CooldownsModule) context.getModuleManager()
                .getModule("cooldowns").orElseThrow(() -> new IllegalStateException("Cooldowns module is missing"));
        CooldownService cooldownService = cooldownsModule.getCooldownService();
        if (cooldownService == null) throw new IllegalStateException("Cooldowns service is unavailable");

        MessageManager messages = context.getService(MessageManager.class);
        CombatService combatService = context.getOptionalService(CombatService.class).orElse(null);
        spawnService = new SpawnService(locationStore, configuration, cooldownService, messages, combatService,
                context, allowedWorlds);
        context.getPlugin().getServer().getPluginManager().registerEvents(spawnService, context.getPlugin());

        cooldownEndedListener = spawnService::onCooldownEnded;
        context.subscribe(CooldownEndedEvent.class, cooldownEndedListener);

        context.registerService(SpawnService.class, spawnService);
        context.registerCommand(new SpawnCommand(spawnService, messages));
        context.registerCommand(new SpawnsHelpCommand(messages));
        context.registerCommand(new SetSpawnCommand(spawnService, messages));
        context.registerCommand(new SetExitCommand(spawnService, messages));

        context.getPlugin().getLogger().info("Spawns module initialized. Overworld spawn: "
                + (locationStore.isSet() ? (locationStore.isWorldAvailable() ? "configured" : "world unavailable") : "not set")
                + ", Nether exit: " + (locationStore.isExitSet("nether") ? "configured" : "not set")
                + ", End exit: " + (locationStore.isExitSet("end") ? "configured" : "not set"));
    }


    /**
     * Migrates existing servers' customized spawn messages without discarding
     * their text. The legacy section is retained for a safe, reversible upgrade.
     */
    private void migrateLegacyMessages(ConfigManager configs) {
        FileConfiguration messages = configs.getConfig("messages.yml");
        String[][] mappings = {
                {"set", "set"},
                {"teleporting", "teleporting"},
                {"teleported", "teleport"},
                {"teleported-other", "teleport-other"},
                {"cancelled", "teleport-cancelled"},
                {"already-teleporting", "already-teleporting"},
                {"not-set", "not-set"},
                {"invalid-world", "invalid-world"},
                {"cooldown-unavailable", "cooldown-unavailable"},
                {"in-combat", "in-combat"},
                {"target-in-combat", "target-in-combat"}
        };
        boolean changed = false;
        for (String[] mapping : mappings) {
            String newPath = "spawns." + mapping[0];
            String oldPath = "spawn." + mapping[1];
            if (!messages.contains(newPath) && messages.contains(oldPath)) {
                messages.set(newPath, messages.get(oldPath));
                changed = true;
            }
        }
        if (!messages.contains("spawns.wrong-dimension")) {
            messages.set("spawns.wrong-dimension", "&cYou must execute this command in the matching dimension.");
            changed = true;
        }
        if (!messages.contains("spawns.help")) {
            messages.set("spawns.help", java.util.Arrays.asList(
                    "&8&m---------------------------------------",
                    "&b&lSpawns Commands",
                    " ",
                    " &f<> &7= &fRequired &7┃ &f[] &7= &fOptional",
                    " ",
                    " &7▶ &b/setspawn [world|nether|end] &7- &fSet a dimension spawn.",
                    " &7▶ &b/setexit <nether|end> &7- &fSet a portal exit destination.",
                    " &7▶ &b/spawn [player] &7- &fTeleport to the Overworld spawn.",
                    " &7▶ &b/spawns &7- &fShow this help page.",
                    "&8&m---------------------------------------"));
            changed = true;
        } else {
            java.util.List<String> help = new java.util.ArrayList<>(messages.getStringList("spawns.help"));
            boolean hasHelpCommand = false;
            for (String line : help) {
                if (line != null && line.toLowerCase(Locale.ROOT).contains("/spawns")) {
                    hasHelpCommand = true;
                    break;
                }
            }
            if (!hasHelpCommand) {
                int insertIndex = Math.max(0, help.size() - 1);
                help.add(insertIndex, " &7▶ &b/spawns &7- &fShow this help page.");
                messages.set("spawns.help", help);
                changed = true;
            }
        }
        if (changed) configs.saveConfig("messages.yml");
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
