package me.gdib.core.utilities;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.event.HandlerList;
import org.bukkit.plugin.PluginManager;

import me.gdib.core.common.command.CommandManager;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.event.EventBus;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import java.util.function.Consumer;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.kernel.CoreContext;
import me.gdib.core.utilities.command.FlyCommand;
import me.gdib.core.utilities.command.GamemodeCommand;
import me.gdib.core.utilities.command.PlaytimeCommand;
import me.gdib.core.utilities.command.NickCommand;
import me.gdib.core.utilities.command.UtilityCommand;
import me.gdib.core.utilities.command.TeleportRequestCommand;
import me.gdib.core.utilities.listener.PlaytimeListener;
import me.gdib.core.utilities.listener.NicknameListener;
import me.gdib.core.utilities.listener.InventoryAccessListener;
import me.gdib.core.utilities.listener.GodModeListener;
import me.gdib.core.utilities.listener.DeathMessageRuleListener;
import me.gdib.core.utilities.service.GodState;
import me.gdib.core.utilities.service.PlaytimeService;
import me.gdib.core.utilities.service.NicknameService;

/**
 * Owns gdibCore's always-on utility commands and services.
 * Utilities are part of the core lifecycle, not ModuleManager modules.
 */
public final class UtilitiesManager {
    private final CoreContext context;
    private final CommandManager commands;
    private final List<String> registeredCommands = new ArrayList<>();
    private PlaytimeService playtimeService;
    private PlaytimeListener playtimeListener;
    private NicknameService nicknameService;
    private NicknameListener nicknameListener;
    private InventoryAccessListener inventoryAccessListener;
    private GodModeListener godModeListener;
    private DeathMessageRuleListener deathMessageRuleListener;
    private TeleportRequestCommand teleportRequestListener;
    private Consumer<CooldownEndedEvent> teleportCooldownListener;
    private UtilitiesPlaceholderExpansion placeholderExpansion;
    private int playtimeTaskId = -1;
    private boolean nicknamePlaceholderRegistered;
    private boolean playtimePlaceholderRegistered;
    private boolean enabled;

    public UtilitiesManager(CoreContext context) {
        if (context == null) throw new IllegalArgumentException("CoreContext cannot be null.");
        this.context = context;
        this.commands = context.getService(CommandManager.class);
    }

    public void enable() {
        if (enabled) return;
        enabled = true;

        register(new GamemodeCommand(context, null));
        register(new GamemodeCommand(context, org.bukkit.GameMode.SURVIVAL));
        register(new GamemodeCommand(context, org.bukkit.GameMode.CREATIVE));
        register(new GamemodeCommand(context, org.bukkit.GameMode.ADVENTURE));
        register(new GamemodeCommand(context, org.bukkit.GameMode.SPECTATOR));
        register(new FlyCommand(context));

        int nicknameMaxLength = Math.max(1, context.getService(CoreConfig.class)
                .getConfiguration().getInt("utilities.nick.max-length", 16));
        nicknameService = new NicknameService(context.getService(StorageManager.class),
                context.getService(SchedulerManager.class), context.getService(TextFormatter.class),
                nicknameMaxLength);
        context.registerService(NicknameService.class, nicknameService);
        nicknameListener = new NicknameListener(nicknameService);
        PluginManager pluginManager = context.getPlugin().getServer().getPluginManager();
        pluginManager.registerEvents(nicknameListener, context.getPlugin());
        nicknameService.initialize().whenComplete((ignored, error) -> {
            if (error != null) {
                context.getPlugin().getLogger().severe("[Utilities] Nickname initialization failed: "
                        + error.getMessage());
            } else {
                context.getPlugin().getLogger().info("[Utilities] Nickname service initialized.");
            }
        });
        register(new NickCommand(nicknameService, context.getService(MessageManager.class)));

        String[] utilityCommands = {
            "itemstack", "itemrename", "enderchest", "checkinv", "feed", "heal",
            "workbench", "anvil", "ping", "tp", "tphere", "back", "repair",
            "hat", "clearinventory", "trash", "near", "speed", "skull", "helpop",
            "day", "night", "time", "broadcast", "kill", "killall", "god",
            "effect", "weather", "top", "exp", "sudo", "enchant"
        };
        for (String commandName : utilityCommands) register(new UtilityCommand(context, commandName));

        String[] teleportRequestCommands = { "tpa", "tpaall", "tpaccept", "tpahere", "tpall", "tpauto", "tpacancel" };
        for (String commandName : teleportRequestCommands) register(new TeleportRequestCommand(context, commandName));
        teleportRequestListener = new TeleportRequestCommand(context, "tpa");
        pluginManager.registerEvents(teleportRequestListener, context.getPlugin());
        teleportCooldownListener = teleportRequestListener::onCooldownEnded;
        context.getService(EventBus.class).subscribe(CooldownEndedEvent.class, teleportCooldownListener);

        inventoryAccessListener = new InventoryAccessListener(context.getPlugin());
        godModeListener = new GodModeListener();
        pluginManager.registerEvents(inventoryAccessListener, context.getPlugin());
        pluginManager.registerEvents(godModeListener, context.getPlugin());
        deathMessageRuleListener = new DeathMessageRuleListener();
        for (org.bukkit.World world : context.getPlugin().getServer().getWorlds()) deathMessageRuleListener.apply(world);
        pluginManager.registerEvents(deathMessageRuleListener, context.getPlugin());

        playtimeService = new PlaytimeService(context.getService(StorageManager.class),
                context.getService(SchedulerManager.class));
        context.registerService(PlaytimeService.class, playtimeService);
        playtimeListener = new PlaytimeListener(playtimeService);
        pluginManager.registerEvents(playtimeListener, context.getPlugin());
        playtimeService.initialize().whenComplete((ignored, error) -> {
            if (error != null) {
                context.getPlugin().getLogger().severe("[Utilities] Playtime initialization failed: "
                        + error.getMessage() + ". Legacy statistic records were left untouched.");
            } else {
                context.getPlugin().getLogger().info("[Utilities] Playtime service initialized.");
            }
        });
        playtimeTaskId = context.getService(SchedulerManager.class)
                .runTimer(playtimeService::saveSnapshots, 1200L, 1200L);
        register(new PlaytimeCommand(playtimeService, context.getService(MessageManager.class)));

        PlaceholderManager placeholders = context.getService(PlaceholderManager.class);
        placeholders.register("gdib_playtime", player -> playtimeService.getFormattedPlaytime(player));
        playtimePlaceholderRegistered = true;
        placeholders.register("gdib_nickname", player -> nicknameService == null
                ? player.getName() : nicknameService.getNickname(player));
        nicknamePlaceholderRegistered = true;

        if (pluginManager.isPluginEnabled("PlaceholderAPI")) {
            placeholderExpansion = new UtilitiesPlaceholderExpansion(context.getPlugin(), context);
            if (!placeholderExpansion.register()) {
                context.getPlugin().getLogger().warning("[Utilities] Could not register PlaceholderAPI expansion.");
                placeholderExpansion = null;
            } else {
                context.getPlugin().getLogger().info("[Utilities] PlaceholderAPI expansion registered.");
            }
        }

        context.getPlugin().getLogger().info("[Utilities] Utility services initialized.");
    }

    private void register(CoreCommand command) {
        commands.registerCommand(command);
        registeredCommands.add(command.getName());
    }

    public void disable() {
        if (!enabled) return;
        for (String name : registeredCommands) commands.unregisterCommand(name);
        registeredCommands.clear();

        if (playtimeTaskId >= 0) {
            context.getService(SchedulerManager.class).cancelTask(playtimeTaskId);
            playtimeTaskId = -1;
        }
        if (playtimeListener != null) {
            HandlerList.unregisterAll(playtimeListener);
            playtimeListener = null;
        }
        if (nicknameListener != null) {
            HandlerList.unregisterAll(nicknameListener);
            nicknameListener = null;
        }
        if (inventoryAccessListener != null) {
            HandlerList.unregisterAll(inventoryAccessListener);
            inventoryAccessListener = null;
        }
        if (godModeListener != null) {
            HandlerList.unregisterAll(godModeListener);
            godModeListener = null;
        }
        if (teleportRequestListener != null) {
            teleportRequestListener.shutdown();
            HandlerList.unregisterAll(teleportRequestListener);
            teleportRequestListener = null;
        }
        if (teleportCooldownListener != null) {
            context.getService(EventBus.class).unsubscribe(CooldownEndedEvent.class, teleportCooldownListener);
            teleportCooldownListener = null;
        }
        TeleportRequestCommand.clearRuntimeState();
        if (deathMessageRuleListener != null) {
            HandlerList.unregisterAll(deathMessageRuleListener);
            deathMessageRuleListener = null;
        }
        GodState.clear();
        UtilityCommand.clearRuntimeState();
        InventoryAccessListener.clear();
        if (playtimeService != null) {
            PlaytimeService service = playtimeService;
            context.trackShutdownTask("Playtime persistence", service.shutdown());
            context.getServiceRegistry().unregister(PlaytimeService.class);
            playtimeService = null;
        }
        if (nicknameService != null) {
            NicknameService service = nicknameService;
            context.trackShutdownTask("Nickname persistence", service.shutdown());
            context.getServiceRegistry().unregister(NicknameService.class);
            nicknameService = null;
        }
        if (placeholderExpansion != null) {
            placeholderExpansion.unregister();
            placeholderExpansion = null;
        }
        PlaceholderManager placeholders = context.getService(PlaceholderManager.class);
        if (playtimePlaceholderRegistered) {
            placeholders.unregister("gdib_playtime");
            playtimePlaceholderRegistered = false;
        }
        if (nicknamePlaceholderRegistered) {
            placeholders.unregister("gdib_nickname");
            nicknamePlaceholderRegistered = false;
        }
        enabled = false;
    }

    public boolean isEnabled() { return enabled; }



}
