package me.gdib.core.modules.clans;

import java.util.Collections;
import java.util.Map;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.common.placeholder.PlaceholderManager;
import org.bukkit.entity.Player;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.clans.config.ClanRanksConfig;
import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.clans.storage.ClanRepository;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.clans.command.ClanCommand;
import me.gdib.core.modules.clans.command.ClanAdminCommand;
import me.gdib.core.modules.clans.listener.ClanCombatProtectionListener;
import org.bukkit.event.HandlerList;

/** Clan identity, membership and persistent clan data. */
public final class ClansModule extends AbstractModule {
    private static final String RANKS_FILE = "modules/clans/ranks.yml";

    private ClanService clanService;
    private me.gdib.core.modules.clans.service.ClanRallyService rallyService;
    private ClanCommand clanCommand;
    private ClanAdminCommand clanAdminCommand;
    private ClansConfig configuration;
    private ClanRanksConfig ranksConfiguration;
    private ConfigManager configManager;
    private ClanCombatProtectionListener combatProtectionListener;
    private me.gdib.core.modules.clans.listener.ClanChatListener chatListener;
    private me.gdib.core.modules.clans.listener.ClanProgressionListener progressionListener;
    private PlaceholderManager placeholders;
    private final java.util.List<String> ownedPlaceholders = new java.util.ArrayList<>();

    public ClansModule() {
        super(new ModuleDescriptor("clans", "Clan identity, membership, progression and relations.",
                Collections.emptyList(), true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        configManager = context.getService(ConfigManager.class);
        configuration = ClansConfig.load(context.getModuleConfig().getConfig());
        context.registerService(ClansConfig.class, configuration);
        placeholders = context.getService(PlaceholderManager.class);
        registerPlaceholders();
        FileConfiguration ranksFile = configManager.loadConfig(RANKS_FILE);
        ranksConfiguration = ClanRanksConfig.load(ranksFile);

        ClanRepository repository = new ClanRepository(context.getService(StorageManager.class),
                context.getPlugin().getLogger());
        clanService = new ClanService(repository, context.getPlugin().getLogger(), context.getPlugin(), ranksConfiguration);
        context.registerService(ClanService.class, clanService);
        rallyService = new me.gdib.core.modules.clans.service.ClanRallyService(context.getPlugin());
        context.registerService(me.gdib.core.modules.clans.service.ClanRallyService.class, rallyService);
        MessageManager messages = context.getService(MessageManager.class);
        chatListener = new me.gdib.core.modules.clans.listener.ClanChatListener(clanService, configuration, messages);
        context.getPlugin().getServer().getPluginManager().registerEvents(chatListener, context.getPlugin());
        clanCommand = new ClanCommand(clanService, context.getService(EconomyService.class), configuration, context.getService(CoreConfig.class), ranksConfiguration, messages, chatListener,
                () -> context.getOptionalService(StatsService.class).orElse(null), rallyService);
        context.registerCommand(clanCommand);
        clanAdminCommand = new ClanAdminCommand(clanService, ranksConfiguration, configuration, context.getService(CoreConfig.class), messages, chatListener, rallyService);
        context.registerCommand(clanAdminCommand);
        combatProtectionListener = new ClanCombatProtectionListener(clanService, configuration, messages);
        context.getPlugin().getServer().getPluginManager().registerEvents(combatProtectionListener, context.getPlugin());
        progressionListener = new me.gdib.core.modules.clans.listener.ClanProgressionListener(clanService, configuration, messages);
        context.getPlugin().getServer().getPluginManager().registerEvents(progressionListener, context.getPlugin());

        ClanService service = clanService;
        java.util.concurrent.CompletableFuture<Map<java.util.UUID, Clan>> loadFuture = service.load();
        context.trackShutdownTask("Clans initial data load", loadFuture);
        loadFuture.whenComplete((loaded, error) -> {
            try {
                context.runSync(() -> {
                    if (clanService != service || service == null)
                        return;
                    if (error != null) {
                        context.getPlugin().getLogger().severe("[Clans] Could not load clan records: "
                                + rootMessage(error));
                        return;
                    }
                    int count = service.completeLoad(loaded == null ? Collections.emptyMap() : loaded);
                    if (clanCommand != null) clanCommand.schedulePendingInvitationExpirations();
                    context.getPlugin().getLogger().info("[Clans] Loaded " + count + " clan record(s).");
                });
            } catch (RuntimeException exception) {
                context.getPlugin().getLogger().warning("[Clans] Could not complete initial data loading: "
                        + exception.getMessage());
            }
        });
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (chatListener != null) { HandlerList.unregisterAll(chatListener); chatListener = null; }
        if (combatProtectionListener != null) {
            HandlerList.unregisterAll(combatProtectionListener);
            combatProtectionListener = null;
        }
        if (progressionListener != null) {
            HandlerList.unregisterAll(progressionListener);
            progressionListener = null;
        }
        if (rallyService != null) {
            rallyService.clear();
            context.unregisterService(me.gdib.core.modules.clans.service.ClanRallyService.class);
            rallyService = null;
        }
        if (clanService != null) {
            ClanService service = clanService;
            context.trackShutdownTask("Clans service shutdown", service.shutdown());
            context.unregisterService(ClanService.class);
            clanService = null;
        }
        if (context.getModuleConfig() != null) {
            try {
                context.getModuleConfig().unload();
            } catch (RuntimeException exception) {
                context.getPlugin().getLogger().warning("[Clans] Could not unload config.yml: "
                        + exception.getMessage());
            }
        }
        if (configManager != null && configManager.isLoaded(RANKS_FILE)) {
            try {
                configManager.saveConfig(RANKS_FILE);
                configManager.unloadConfig(RANKS_FILE);
            } catch (RuntimeException exception) {
                context.getPlugin().getLogger().warning("[Clans] Could not unload ranks.yml: "
                        + exception.getMessage());
            }
        }
        unregisterPlaceholders();
        clanCommand = null;
        clanAdminCommand = null;
        context.unregisterService(ClansConfig.class);
        configuration = null;
        ranksConfiguration = null;
        configManager = null;
        placeholders = null;
    }

    private void registerPlaceholders() {
        registerPlaceholder("gdib_clans_name", player -> {
            Clan clan = clanFor(player);
            return clan == null ? "" : clan.getName();
        });
        registerPlaceholder("gdib_clans_tag", player -> {
            Clan clan = clanFor(player);
            return clan == null || clan.getTag() == null ? "" : clan.getTag();
        });
        registerPlaceholder("gdib_clans_display", player -> {
            Clan clan = clanFor(player);
            if (clan == null) return "&cNone";
            String identity = clan.getTag() == null || clan.getTag().trim().isEmpty()
                    ? clan.getName() : clan.getTag();
            String color = configuration.getClanDisplayColor();
            return configuration.isClanDisplayBrackets()
                    ? color + "[" + identity + color + "]" : color + identity;
        });
    }

    private Clan clanFor(Player player) {
        return player == null || clanService == null || !clanService.isReady()
                ? null : clanService.getClanByMember(player.getUniqueId()).orElse(null);
    }

    private void registerPlaceholder(String key, java.util.function.Function<Player, String> provider) {
        if (placeholders.isRegistered(key))
            throw new IllegalStateException("Placeholder is already registered: " + key);
        placeholders.register(key, provider);
        ownedPlaceholders.add(key);
    }

    private void unregisterPlaceholders() {
        if (placeholders == null) return;
        for (String key : ownedPlaceholders) placeholders.unregister(key);
        ownedPlaceholders.clear();
    }

    public ClansConfig getConfiguration() { return configuration; }
    public ClanRanksConfig getRanksConfiguration() { return ranksConfiguration; }

    private static String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
