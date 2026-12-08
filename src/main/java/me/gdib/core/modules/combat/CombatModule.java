package me.gdib.core.modules.combat;

import java.util.Arrays;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.PluginManager;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.command.CombatCommand;
import me.gdib.core.modules.combat.config.CombatConfig;
import me.gdib.core.modules.combat.listener.CombatDamageListener;
import me.gdib.core.modules.combat.listener.CombatDeathListener;
import me.gdib.core.modules.combat.listener.CombatPearlListener;
import me.gdib.core.modules.combat.listener.CombatImpactListener;
import me.gdib.core.modules.combat.listener.CombatPotionListener;
import me.gdib.core.modules.combat.listener.CombatFlightListener;
import me.gdib.core.modules.combat.log.CombatLogListener;
import me.gdib.core.modules.combat.service.CombatServiceImpl;
import me.gdib.core.modules.combat.restriction.CombatCommandRestriction;
import me.gdib.core.modules.combat.tagging.CombatTagManager;
import me.gdib.core.modules.combat.tagging.CombatImpactResolver;
import me.gdib.core.modules.cooldowns.CooldownsModule;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.event.CooldownStartedEvent;
import me.gdib.core.modules.cooldowns.event.CooldownRenewedEvent;
import me.gdib.core.modules.cooldowns.model.CooldownEndReason;
import me.gdib.core.modules.cooldowns.model.CooldownInstance;
import me.gdib.core.modules.cooldowns.service.CooldownService;

/** Combat tagging, status commands and integration with the shared Cooldowns engine. */
public final class CombatModule extends AbstractModule {
    private CombatDamageListener damageListener;
    private CombatPearlListener pearlListener;
    private CombatImpactListener impactListener;
    private CombatPotionListener potionListener;
    private CombatFlightListener flightListener;
    private CombatDeathListener deathListener;
    private CombatLogListener combatLogListener;
    private CombatCommandRestriction commandRestriction;
    private Consumer<CooldownStartedEvent> cooldownStartedListener;
    private Consumer<CooldownRenewedEvent> cooldownRenewedListener;
    private CombatService combatService;
    private CooldownService cooldownService;
    private Consumer<CooldownEndedEvent> cooldownEndedListener;

    public CombatModule() {
        super(new ModuleDescriptor("combat", "Combat tagging and combat-state API.", Arrays.asList("cooldowns"), true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        CombatConfig configuration = CombatConfig.load(context.getModuleConfig().getConfig());
        CooldownsModule cooldownsModule = (CooldownsModule) context.getModuleManager()
                .getModule("cooldowns").orElseThrow(() -> new IllegalStateException("Cooldowns module is missing"));
        cooldownService = cooldownsModule.getCooldownService();
        if (cooldownService == null) throw new IllegalStateException("Cooldowns service is unavailable");

        MessageManager messages = context.getService(MessageManager.class);
        combatService = new CombatServiceImpl(cooldownService, context.getPlugin().getLogger());
        CombatTagManager tagManager = new CombatTagManager(combatService, messages);
        CombatImpactResolver impactResolver = new CombatImpactResolver(configuration, tagManager);
        damageListener = new CombatDamageListener(configuration, tagManager, impactResolver);
        pearlListener = new CombatPearlListener(configuration, impactResolver);
        impactListener = new CombatImpactListener(context.getPlugin(), configuration, impactResolver);
        potionListener = new CombatPotionListener(configuration, impactResolver);
        flightListener = new CombatFlightListener(configuration, combatService);
        deathListener = new CombatDeathListener(combatService, configuration);
        combatLogListener = new CombatLogListener(context.getPlugin(), combatService, configuration, messages);
        commandRestriction = new CombatCommandRestriction(configuration, combatService, messages);

        PluginManager pluginManager = context.getPlugin().getServer().getPluginManager();
        pluginManager.registerEvents(damageListener, context.getPlugin());
        pluginManager.registerEvents(pearlListener, context.getPlugin());
        pluginManager.registerEvents(impactListener, context.getPlugin());
        pluginManager.registerEvents(potionListener, context.getPlugin());
        pluginManager.registerEvents(flightListener, context.getPlugin());
        pluginManager.registerEvents(deathListener, context.getPlugin());
        pluginManager.registerEvents(combatLogListener, context.getPlugin());
        pluginManager.registerEvents(commandRestriction, context.getPlugin());

        context.registerService(CombatService.class, combatService);
        context.registerCommand(new CombatCommand(combatService, messages));

        cooldownStartedListener = event -> {
            CooldownInstance instance = event.getInstance();
            if (!CombatServiceImpl.COOLDOWN_ID.equalsIgnoreCase(instance.getCooldownId())) return;
            Player player = Bukkit.getPlayer(instance.getPlayerId());
            if (player != null && flightListener != null) flightListener.onCombatTagged(player);
        };
        cooldownRenewedListener = event -> {
            CooldownInstance instance = event.getCurrent();
            if (!CombatServiceImpl.COOLDOWN_ID.equalsIgnoreCase(instance.getCooldownId())) return;
            Player player = Bukkit.getPlayer(instance.getPlayerId());
            if (player != null && flightListener != null) flightListener.onCombatTagged(player);
        };
        cooldownEndedListener = event -> {
            CooldownInstance instance = event.getInstance();
            if (!CombatServiceImpl.COOLDOWN_ID.equalsIgnoreCase(instance.getCooldownId())) return;
            Player player = Bukkit.getPlayer(instance.getPlayerId());
            if (player != null && player.isOnline()) {
                if (flightListener != null) flightListener.onCombatEnded(player);
                if (event.getReason() == CooldownEndReason.EXPIRED)
                    messages.send(player, "combat.ended", java.util.Collections.<String, String>emptyMap());
            }
        };
        context.subscribe(CooldownStartedEvent.class, cooldownStartedListener);
        context.subscribe(CooldownRenewedEvent.class, cooldownRenewedListener);
        context.subscribe(CooldownEndedEvent.class, cooldownEndedListener);

        context.getPlugin().getLogger().info("Combat tagging listeners registered.");
        context.getPlugin().getLogger().info("Combat command registered.");
        context.getPlugin().getLogger().info("Combat API registered successfully.");
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (damageListener != null) HandlerList.unregisterAll(damageListener);
        if (pearlListener != null) { HandlerList.unregisterAll(pearlListener); pearlListener.shutdown(); }
        if (impactListener != null) { HandlerList.unregisterAll(impactListener); impactListener.shutdown(); }
        if (potionListener != null) HandlerList.unregisterAll(potionListener);
        if (flightListener != null) { HandlerList.unregisterAll(flightListener); flightListener.shutdown(); }
        if (deathListener != null) HandlerList.unregisterAll(deathListener);
        if (combatLogListener != null) { HandlerList.unregisterAll(combatLogListener); combatLogListener.shutdown(); }
        if (commandRestriction != null) HandlerList.unregisterAll(commandRestriction);
        if (cooldownService != null) {
            for (CooldownInstance instance : cooldownService.getAllActive()) {
                if (CombatServiceImpl.COOLDOWN_ID.equals(instance.getCooldownId())) {
                    cooldownService.cancel(instance.getPlayerId(), CombatServiceImpl.COOLDOWN_ID);
                }
            }
        }
        context.unregisterService(CombatService.class);
        damageListener = null;
        pearlListener = null;
        impactListener = null;
        potionListener = null;
        commandRestriction = null;
        cooldownStartedListener = null;
        cooldownRenewedListener = null;
        cooldownEndedListener = null;
        flightListener = null;
        deathListener = null;
        combatLogListener = null;
        combatService = null;
        cooldownService = null;
    }
}
