package me.gdib.core.modules.milestones;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.modules.milestones.service.MilestonesService;
import me.gdib.core.modules.milestones.storage.MilestonesRepository;
import me.gdib.core.modules.milestones.storage.MilestoneDeliveryJournal;
import me.gdib.core.modules.milestones.service.MilestoneRewardService;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.modules.milestones.listener.MilestonesProgressListener;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.utilities.service.PlaytimeService;
import org.bukkit.event.HandlerList;

/**
 * Milestone progression and reward module.
 *
 * Owns milestone configuration and initializes the persistent progression service.
 */
public final class MilestonesModule extends AbstractModule {

    private static final List<String> CATEGORY_FILES = Arrays.asList(
            "modules/milestones/player/kills.yml",
            "modules/milestones/player/levels.yml",
            "modules/milestones/player/killstreak.yml",
            "modules/milestones/player/playtime.yml",
            "modules/milestones/clan/kills.yml",
            "modules/milestones/clan/levels.yml",
            "modules/milestones/clan/killstreak.yml",
            "modules/milestones/clan/koth-captures.yml");

    private static final List<String> SUPPORT_FILES = Arrays.asList(
            "modules/milestones/menus.yml",
            "modules/milestones/kill-rewards.yml");

    private ConfigManager configManager;
    private MilestonesService milestonesService;
    private MilestoneRewardService rewardService;
    private MilestoneDeliveryJournal deliveryJournal;
    private me.gdib.core.modules.milestones.gui.MilestonesMenuListener menuListener;
    private me.gdib.core.modules.milestones.command.MilestonesCommand milestonesCommand;
    private me.gdib.core.modules.milestones.command.MilestonesAdminCommand milestonesAdminCommand;
    private MilestonesProgressListener progressListener;
    private me.gdib.core.modules.milestones.listener.MilestoneKillRewardListener killRewardListener;
    private ClanService clanService;
    private StatsService statisticsService;
    private PlaytimeService playtimeService;
    private java.util.function.Consumer<java.util.UUID> playtimeChangeListener;
    private java.util.function.Consumer<java.util.UUID> statsChangeListener;
    private java.util.function.BiConsumer<java.util.UUID, java.util.UUID> memberRemovalListener;
    private java.util.function.Consumer<Clan> clanProgressionListener;
    private final List<String> loadedFiles = new ArrayList<>();

    public MilestonesModule() {
        super(new ModuleDescriptor("milestones", "Player and clan milestone progression and rewards.",
                Arrays.asList("statistics", "clans"), true));
    }

    @Override
    public void onEnable(ModuleContext context) {
        configManager = context.getService(ConfigManager.class);
        loadedFiles.clear();

        // The module config is loaded by ModuleContext. Validate the top-level
        // behavior switches before loading category definitions.
        FileConfiguration configuration = context.getModuleConfig().getConfig();
        validateConfiguration(context, configuration);

        for (String file : SUPPORT_FILES) {
            loadFile(file);
        }
        for (String file : CATEGORY_FILES) {
            loadFile(file);
        }
        validateMenuAndDefinitions(context);

        deliveryJournal = new MilestoneDeliveryJournal(context.getService(StorageManager.class));
        context.registerService(MilestoneDeliveryJournal.class, deliveryJournal);

        milestonesService = new MilestonesService(
                new MilestonesRepository(context.getService(StorageManager.class), context.getPlugin().getLogger()),
                context.getPlugin().getLogger());
        registerDefinitions(context);
        context.registerService(MilestonesService.class, milestonesService);
        rewardService = new MilestoneRewardService(milestonesService, configManager,
                context.getOptionalService(EconomyService.class).orElse(null), configuration, deliveryJournal,
                context.getPlugin(), context.getPlugin().getLogger());
        context.registerService(MilestoneRewardService.class, rewardService);
        menuListener = new me.gdib.core.modules.milestones.gui.MilestonesMenuListener(configManager,
                milestonesService, rewardService, context.getService(ClanService.class),
                context.getService(me.gdib.core.common.message.MessageManager.class), configuration,
                !configuration.getBoolean("rewards.automatic", false)
                        && configuration.getBoolean("rewards.claim.require-previous", true));
        context.getPlugin().getServer().getPluginManager().registerEvents(menuListener, context.getPlugin());
        milestonesAdminCommand = new me.gdib.core.modules.milestones.command.MilestonesAdminCommand(
                milestonesService, context.getService(StatsService.class), context.getService(ClanService.class),
                context.getService(me.gdib.core.common.message.MessageManager.class), deliveryJournal,
                context.getService(me.gdib.core.common.config.CoreConfig.class));
        milestonesCommand = new me.gdib.core.modules.milestones.command.MilestonesCommand(menuListener, milestonesAdminCommand);
        context.registerCommand(milestonesCommand);

        // Consume the existing authoritative services; Milestones never maintains duplicate counters.
        StatsService statistics = context.getService(StatsService.class);
        statisticsService = statistics;
        PlaytimeService playtime = context.getOptionalService(PlaytimeService.class).orElse(null);
        playtimeService = playtime;
        clanService = context.getService(ClanService.class);
        progressListener = new MilestonesProgressListener(milestonesService, statistics, playtime, clanService,
                context.getService(me.gdib.core.common.message.MessageManager.class), configuration,
                context.getService(me.gdib.core.common.combat.AntiFarmingService.class));
        killRewardListener = new me.gdib.core.modules.milestones.listener.MilestoneKillRewardListener(
                context.getPlugin(), configManager.getConfig("modules/milestones/kill-rewards.yml"),
                context.getOptionalService(EconomyService.class).orElse(null),
                context.getService(me.gdib.core.common.message.MessageManager.class),
                context.getService(me.gdib.core.common.combat.AntiFarmingService.class));
        context.getPlugin().getServer().getPluginManager().registerEvents(killRewardListener, context.getPlugin());
        context.getPlugin().getServer().getPluginManager().registerEvents(progressListener, context.getPlugin());
        statsChangeListener = playerId -> {
            if (progressListener != null) progressListener.onStatisticsChanged(playerId);
        };
        statistics.addChangeListener(statsChangeListener);
        playtimeChangeListener = playerId -> {
            if (progressListener != null) progressListener.onPlaytimeChanged(playerId);
        };
        if (playtimeService != null) playtimeService.addChangeListener(playtimeChangeListener);
        memberRemovalListener = (clanId, memberId) -> {
            if (milestonesService != null) milestonesService.revokeClanMember(clanId, memberId);
        };
        clanService.addMemberRemovalListener(memberRemovalListener);
        clanProgressionListener = clan -> {
            if (milestonesService == null || !milestonesService.isReady() || clan == null) return;
            java.util.Set<java.util.UUID> members = new java.util.LinkedHashSet<>(clan.getMembers().keySet());
            if (configuration.getBoolean("categories.clan.kills", false))
                progressListener.notifyClanUnlocks(clan, "kills", milestonesService.synchronizeProgress(me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                        clan.getUniqueId(), "kills", clan.getKills(), members));
            if (configuration.getBoolean("categories.clan.levels", false))
                progressListener.notifyClanUnlocks(clan, "levels", milestonesService.synchronizeProgress(me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                        clan.getUniqueId(), "levels", clan.getLevel(), members));
        };
        clanService.addProgressionListener(clanProgressionListener);
        context.runTimer(() -> {
            if (progressListener != null) progressListener.synchronizeOnlinePlaytime();
        }, 1200L, 1200L);
        final int[] bootstrapTask = new int[1];
        bootstrapTask[0] = context.runTimer(() -> {
            if (milestonesService == null || !milestonesService.isReady() || !statistics.isReady()
                    || clanService == null || !clanService.isReady()) return;
            if (progressListener != null) {
                for (org.bukkit.entity.Player player : context.getPlugin().getServer().getOnlinePlayers())
                    progressListener.synchronizePlayer(player.getUniqueId());
            }
            for (Clan clan : clanService.getAllClans()) {
                java.util.Set<java.util.UUID> members = new java.util.LinkedHashSet<>(clan.getMembers().keySet());
                if (configuration.getBoolean("categories.clan.kills", false))
                    progressListener.notifyClanUnlocks(clan, "kills", milestonesService.synchronizeProgress(
                            me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                            clan.getUniqueId(), "kills", clan.getKills(), members));
                if (configuration.getBoolean("categories.clan.levels", false))
                    progressListener.notifyClanUnlocks(clan, "levels", milestonesService.synchronizeProgress(
                            me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                            clan.getUniqueId(), "levels", clan.getLevel(), members));
                if (configuration.getBoolean("categories.clan.killstreak", false)) {
                    long highestMemberStreak = 0L;
                    for (java.util.UUID memberId : members) {
                        me.gdib.core.modules.statistics.model.PlayerStats memberStats = statistics.get(memberId);
                        if (memberStats != null) highestMemberStreak = Math.max(highestMemberStreak, memberStats.getKillstreak());
                    }
                    progressListener.notifyClanUnlocks(clan, "killstreak", milestonesService.maximizeProgress(
                            me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                            clan.getUniqueId(), "killstreak", highestMemberStreak, members));
                }
            }
            context.cancelTask(bootstrapTask[0]);
        }, 20L, 20L);

        MilestonesService service = milestonesService;
        java.util.concurrent.CompletableFuture<java.util.Map<String, me.gdib.core.modules.milestones.model.MilestoneRecord>> loadFuture = service.load();
        context.trackShutdownTask("Milestones initial data load", loadFuture);
        loadFuture.whenComplete((loaded, error) -> {
            try {
                context.runSync(() -> {
                    if (milestonesService != service) return;
                    if (error != null) {
                        context.getPlugin().getLogger().severe("[Milestones] Could not load milestone records: " + rootMessage(error));
                        return;
                    }
                    service.completeLoad(loaded == null ? java.util.Collections.emptyMap() : loaded);
                    context.getPlugin().getLogger().info("[Milestones] Loaded " + (loaded == null ? 0 : loaded.size()) + " progress record(s).");
                });
            } catch (RuntimeException exception) {
                context.getPlugin().getLogger().warning("[Milestones] Could not complete initial data loading: " + exception.getMessage());
            }
        });

        java.util.concurrent.CompletableFuture<java.util.List<MilestoneDeliveryJournal.Entry>> journalFuture = deliveryJournal.loadUnfinished();
        context.trackShutdownTask("Milestones delivery journal scan", journalFuture);
        journalFuture.whenComplete((entries, error) -> {
            if (error != null) {
                context.getPlugin().getLogger().severe("[Milestones] Could not inspect unfinished reward deliveries: " + rootMessage(error));
                return;
            }
            if (entries != null && !entries.isEmpty()) {
                context.getPlugin().getLogger().warning("[Milestones] Found " + entries.size()
                        + " unfinished reward delivery record(s). They will not be replayed automatically; reconciliation is required.");
            }
        });

        if (configuration.getBoolean("rewards.automatic", false)) {
            context.runTimer(() -> processAutomaticRewards(context), 20L, 20L);
        }

        context.getPlugin().getLogger().info("[Milestones] Configuration initialized ("
                + enabledCategoryCount(configuration) + " enabled categories).");
    }

    /**
     * Delivers automatic rewards to online eligible players. Repeated scans are safe:
     * the reward service serializes each claimant/milestone and the journal prevents replay.
     * Offline clan members are processed when they next join.
     */
    private void processAutomaticRewards(ModuleContext context) {
        if (milestonesService == null || !milestonesService.isReady() || rewardService == null
                || !rewardService.isAutomatic() || clanService == null || !clanService.isReady()) return;

        for (org.bukkit.entity.Player player : context.getPlugin().getServer().getOnlinePlayers()) {
            java.util.UUID playerId = player.getUniqueId();
            for (String category : Arrays.asList("kills", "levels", "killstreak", "playtime")) {
                if (!context.getModuleConfig().getConfig().getBoolean("categories.player." + category, false)) continue;
                me.gdib.core.modules.milestones.model.MilestoneRecord record = milestonesService.getRecord(
                        me.gdib.core.modules.milestones.model.MilestoneScope.PLAYER, playerId, category);
                if (record == null) continue;
                for (Integer milestoneId : new java.util.ArrayList<>(record.getUnlocked())) {
                    if (milestonesService.checkClaim(me.gdib.core.modules.milestones.model.MilestoneScope.PLAYER,
                            playerId, category, milestoneId, playerId, false)
                            == MilestonesService.ClaimStatus.CLAIMABLE) {
                        rewardService.claimAutomaticallyAsync(player,
                                me.gdib.core.modules.milestones.model.MilestoneScope.PLAYER,
                                playerId, category, milestoneId, null).whenComplete((result, error) -> {
                            if (error == null && result == MilestoneRewardService.Result.SUCCESS) {
                                context.runSync(() -> {
                                    if (player.isOnline()) player.sendMessage(context.getService(
                                            me.gdib.core.common.message.MessageManager.class).get(
                                                    "milestones.rewards.claimed-automatic",
                                                    java.util.Collections.singletonMap("milestone", String.valueOf(milestoneId))));
                                });
                            }
                        });
                    }
                }
            }

            Clan clan = clanService.getClanByMember(playerId).orElse(null);
            if (clan == null) continue;
            for (String category : Arrays.asList("kills", "levels", "killstreak", "koth-captures")) {
                if (!context.getModuleConfig().getConfig().getBoolean("categories.clan." + category, false)) continue;
                me.gdib.core.modules.milestones.model.MilestoneRecord record = milestonesService.getRecord(
                        me.gdib.core.modules.milestones.model.MilestoneScope.CLAN, clan.getUniqueId(), category);
                if (record == null) continue;
                for (Integer milestoneId : new java.util.ArrayList<>(record.getUnlocked())) {
                    if (!record.isEligible(milestoneId, playerId)) continue;
                    if (milestonesService.checkClaim(me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                            clan.getUniqueId(), category, milestoneId, playerId, false)
                            == MilestonesService.ClaimStatus.CLAIMABLE) {
                        rewardService.claimAutomaticallyAsync(player,
                                me.gdib.core.modules.milestones.model.MilestoneScope.CLAN,
                                clan.getUniqueId(), category, milestoneId, clan.getName()).whenComplete((result, error) -> {
                            if (error == null && result == MilestoneRewardService.Result.SUCCESS) {
                                context.runSync(() -> {
                                    if (player.isOnline()) player.sendMessage(context.getService(
                                            me.gdib.core.common.message.MessageManager.class).get(
                                                    "milestones.rewards.claimed-automatic",
                                                    java.util.Collections.singletonMap("milestone", String.valueOf(milestoneId))));
                                });
                            }
                        });
                    }
                }
            }
        }
    }

    private void registerDefinitions(ModuleContext context) {
        for (String file : CATEGORY_FILES) {
            FileConfiguration category = configManager.getConfig(file);
            if (category == null) continue;
            String categoryKey = file.contains("/player/") ? "player-" + file.substring(file.lastIndexOf('/') + 1, file.length() - 4)
                    : "clan-" + file.substring(file.lastIndexOf('/') + 1, file.length() - 4);
            java.util.Map<Integer, Long> requirements = new java.util.LinkedHashMap<>();
            if (category.isConfigurationSection("milestones")) {
                for (String id : category.getConfigurationSection("milestones").getKeys(false)) {
                    try {
                        int milestoneId = Integer.parseInt(id);
                        long requirement = category.getLong("milestones." + id + ".requirement", -1L);
                        requirements.put(milestoneId, requirement);
                    } catch (NumberFormatException exception) {
                        throw new IllegalStateException("[Milestones] Invalid milestone ID '" + id + "' in " + file);
                    }
                }
            }
            milestonesService.registerCategory(categoryKey, requirements);
        }
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private void validateMenuAndDefinitions(ModuleContext context) {
        FileConfiguration menus = configManager.getConfig("modules/milestones/menus.yml");
        if (menus == null) throw new IllegalStateException("[Milestones] Missing menus.yml");

        for (String menu : Arrays.asList("main", "player", "clan")) {
            String base = "gui." + menu;
            int rows = menus.getInt(base + ".rows", 0);
            if (rows < 1 || rows > 6)
                throw new IllegalStateException("[Milestones] Invalid row count at " + base);
            java.util.Set<Integer> occupied = new java.util.HashSet<>();
            org.bukkit.configuration.ConfigurationSection items = menus.getConfigurationSection(base + ".items");
            if (items == null)
                throw new IllegalStateException("[Milestones] Missing items at " + base);
            for (String key : items.getKeys(false)) {
                int slot = menus.getInt(base + ".items." + key + ".slot", -1);
                if (slot < 0 || slot >= rows * 9 || !occupied.add(slot))
                    throw new IllegalStateException("[Milestones] Invalid or duplicated slot " + slot + " at " + base + ".items." + key);
                String material = menus.getString(base + ".items." + key + ".material");
                validateMaterial(material, base + ".items." + key + ".material");
            }
        }

        for (String file : CATEGORY_FILES) {
            FileConfiguration category = configManager.getConfig(file);
            if (category == null)
                throw new IllegalStateException("[Milestones] Missing category file " + file);
            if (category.getInt("rows", 0) != 6)
                throw new IllegalStateException("[Milestones] Category inventory must have six rows: " + file);

            // Navigation uses two shared slots: Back/Previous on the left and
            // Next/Close on the right. Overview remains independent.
            String pagination = "pagination";
            boolean paginationEnabled = category.getBoolean(pagination + ".enabled", true);
            int pages = Math.max(1, category.getInt(pagination + ".pages", 1));
            if (!paginationEnabled) pages = 1;

            int leftSlot = category.getInt(pagination + ".previous.slot",
                    category.getInt("navigation.back.slot", 45));
            int rightSlot = category.getInt(pagination + ".next.slot",
                    category.getInt("navigation.close.slot", 53));
            int overviewSlot = category.getInt("navigation.overview.slot", 49);

            if (leftSlot < 45 || leftSlot > 53 || rightSlot < 45 || rightSlot > 53
                    || leftSlot == rightSlot || overviewSlot < 45 || overviewSlot > 53
                    || overviewSlot == leftSlot || overviewSlot == rightSlot) {
                throw new IllegalStateException("[Milestones] Invalid category navigation slots in " + file);
            }

            for (String control : Arrays.asList("back", "overview", "close")) {
                String path = "navigation." + control;
                validateMaterial(category.getString(path + ".material"), file + "." + path + ".material");
            }
            if (paginationEnabled) {
                validateMaterial(category.getString(pagination + ".previous.material"),
                        file + "." + pagination + ".previous.material");
                validateMaterial(category.getString(pagination + ".next.material"),
                        file + "." + pagination + ".next.material");
            }

            org.bukkit.configuration.ConfigurationSection definitions = category.getConfigurationSection("milestones");
            if (definitions == null) continue;

            java.util.Set<Integer> milestoneIds = new java.util.HashSet<>();
            java.util.Map<Integer, java.util.Set<Integer>> occupiedByPage = new java.util.HashMap<>();
            long previousRequirement = -1L;
            java.util.List<Integer> ordered = new java.util.ArrayList<>();

            for (String rawId : definitions.getKeys(false)) {
                int id;
                try {
                    id = Integer.parseInt(rawId);
                } catch (NumberFormatException ex) {
                    throw new IllegalStateException("[Milestones] Invalid milestone ID " + rawId + " in " + file);
                }
                if (id <= 0 || !milestoneIds.add(id))
                    throw new IllegalStateException("[Milestones] Invalid milestone ID " + rawId + " in " + file);
                ordered.add(id);

                String base = "milestones." + rawId;
                int slot = category.getInt(base + ".slot", -1);
                int page = Math.max(1, category.getInt(base + ".page", 1));
                if (page > pages)
                    throw new IllegalStateException("[Milestones] Milestone " + rawId + " references page " + page
                            + " but " + file + " only configures " + pages + " page(s).");
                if (slot < 0 || slot > 44)
                    throw new IllegalStateException("[Milestones] Invalid milestone slot " + slot + " in " + file);

                java.util.Set<Integer> pageSlots = occupiedByPage.computeIfAbsent(page,
                        ignored -> new java.util.HashSet<>());
                if (!pageSlots.add(slot))
                    throw new IllegalStateException("[Milestones] Duplicated milestone slot " + slot
                            + " on page " + page + " in " + file);

                long requirement = category.getLong(base + ".requirement", -1L);
                if (requirement < 0L)
                    throw new IllegalStateException("[Milestones] Missing/negative requirement for " + rawId + " in " + file);

                for (String state : Arrays.asList("locked", "available", "pending", "claimed")) {
                    if (!category.isString(base + ".display." + state + ".name")
                            || !category.isList(base + ".display." + state + ".lore")) {
                        throw new IllegalStateException("[Milestones] Missing display state " + state
                                + " for milestone " + rawId + " in " + file);
                    }
                }
                if (!category.isConfigurationSection(base + ".rewards"))
                    throw new IllegalStateException("[Milestones] Missing rewards for milestone " + rawId + " in " + file);
            }

            java.util.Collections.sort(ordered);
            for (Integer id : ordered) {
                long requirement = category.getLong("milestones." + id + ".requirement", -1L);
                if (requirement <= previousRequirement)
                    throw new IllegalStateException("[Milestones] Requirements must strictly increase by milestone ID in " + file);
                previousRequirement = requirement;
            }
        }

        if (menus.getBoolean("gui.filler.enabled", false))
            validateMaterial(menus.getString("gui.filler.material"), "gui.filler.material");

        org.bukkit.configuration.ConfigurationSection states = menus.getConfigurationSection("gui.category.states");
        if (states == null)
            throw new IllegalStateException("[Milestones] Missing gui.category.states in menus.yml");
        for (String state : Arrays.asList("locked", "available", "pending", "claimed")) {
            validateMaterial(menus.getString("gui.category.states." + state + ".material"),
                    "gui.category.states." + state + ".material");
        }
    }

    /** Resolve materials against the running server API (1.8.8), not a newer material catalog. */
    private void validateMaterial(String name, String path) {
        if (name == null || name.trim().isEmpty() || org.bukkit.Material.matchMaterial(name.trim()) == null) {
            throw new IllegalStateException("[Milestones] Invalid material at " + path + ": " + name
                    + " (check compatibility with the server version)");
        }
    }

    private void validateConfiguration(ModuleContext context, FileConfiguration configuration) {
        if (!configuration.isConfigurationSection("rewards")) {
            throw new IllegalStateException("[Milestones] Missing rewards configuration section.");
        }
        if (!configuration.isConfigurationSection("categories.player")
                || !configuration.isConfigurationSection("categories.clan")) {
            throw new IllegalStateException("[Milestones] Missing player/clan category configuration.");
        }

        if (configuration.getBoolean("rewards.automatic", false)
                && configuration.getBoolean("rewards.claim.require-previous", true)) {
            context.getPlugin().getLogger().info(
                    "[Milestones] Automatic rewards are enabled; sequential manual claiming is ignored.");
        }
    }

    private int enabledCategoryCount(FileConfiguration configuration) {
        int count = 0;
        for (String category : Arrays.asList("kills", "levels", "killstreak", "playtime")) {
            if (configuration.getBoolean("categories.player." + category, false)) count++;
        }
        for (String category : Arrays.asList("kills", "levels", "killstreak", "koth-captures")) {
            if (configuration.getBoolean("categories.clan." + category, false)) count++;
        }
        return count;
    }

    private void loadFile(String file) {
        configManager.loadConfig(file);
        loadedFiles.add(file);
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (statisticsService != null && statsChangeListener != null) {
            statisticsService.removeChangeListener(statsChangeListener);
        }
        statsChangeListener = null;
        statisticsService = null;
        if (playtimeService != null && playtimeChangeListener != null)
            playtimeService.removeChangeListener(playtimeChangeListener);
        playtimeChangeListener = null;
        playtimeService = null;
        if (menuListener != null) {
            HandlerList.unregisterAll(menuListener);
            menuListener = null;
        }
        if (milestonesCommand != null) {
            context.unregisterCommand("milestones");
            milestonesCommand = null;
        }
        milestonesAdminCommand = null;
        if (progressListener != null) {
            HandlerList.unregisterAll(progressListener);
            progressListener = null;
        }
        if (killRewardListener != null) {
            HandlerList.unregisterAll(killRewardListener);
            killRewardListener = null;
        }
        if (clanService != null && memberRemovalListener != null) {
            clanService.removeMemberRemovalListener(memberRemovalListener);
        }
        if (clanService != null && clanProgressionListener != null) {
            clanService.removeProgressionListener(clanProgressionListener);
        }
        memberRemovalListener = null;
        clanProgressionListener = null;
        clanService = null;
        if (deliveryJournal != null) {
            context.unregisterService(MilestoneDeliveryJournal.class);
            deliveryJournal = null;
        }
        if (milestonesService != null) {
            context.trackShutdownTask("Milestones pending writes", milestonesService.shutdown());
            context.unregisterService(MilestonesService.class);
            if (rewardService != null) {
                context.unregisterService(MilestoneRewardService.class);
                rewardService = null;
            }
            milestonesService = null;
        }
        if (configManager != null) {
            for (String file : loadedFiles) {
                try {
                    configManager.saveConfig(file);
                    configManager.unloadConfig(file);
                } catch (RuntimeException exception) {
                    context.getPlugin().getLogger().warning(
                            "[Milestones] Could not unload " + file + ": " + exception.getMessage());
                }
            }
        }
        loadedFiles.clear();
        configManager = null;
        try {
            context.getModuleConfig().unload();
        } catch (RuntimeException exception) {
            context.getPlugin().getLogger().warning(
                    "[Milestones] Could not unload module config: " + exception.getMessage());
        }
    }
}
