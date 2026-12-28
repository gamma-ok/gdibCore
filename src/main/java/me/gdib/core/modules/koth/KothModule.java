package me.gdib.core.modules.koth;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.koth.command.KothCommand;
import me.gdib.core.modules.koth.listener.KothListener;
import me.gdib.core.modules.koth.service.KothClaimMenuManager;
import me.gdib.core.modules.koth.service.KothManager;
import me.gdib.core.modules.koth.service.KothManager.KothEvent;
import me.gdib.core.modules.koth.service.KothRewardMenuManager;
import me.gdib.core.modules.koth.service.KothRewardService;
import me.gdib.core.modules.koth.service.KothScheduleManager;

/** KoTH arena, capture-event, reward and scheduling module. */
public final class KothModule extends AbstractModule {

    private KothManager manager;
    private KothScheduleManager schedules;
    private KothRewardMenuManager rewardMenus;
    private KothRewardService rewardService;
    private KothClaimMenuManager claimMenus;
    private KothListener listener;
    private PlaceholderManager placeholders;
    private final List<String> ownedPlaceholders = new ArrayList<>();

    public KothModule() {
        super(new ModuleDescriptor("koth", "King of the Hill arenas, capture events and rewards.",
                Collections.emptyList(), false));
    }

    @Override
    public void onEnable(ModuleContext context) {
        manager = new KothManager(context);
        schedules = new KothScheduleManager(manager, context.getPlugin().getDataFolder());
        rewardService = new KothRewardService(context);
        manager.setRewardService(rewardService);

        java.util.concurrent.CompletableFuture<Void> rewardLoad = rewardService.load();
        context.trackShutdownTask("KoTH pending reward load", rewardLoad);
        rewardLoad.whenComplete((ignored, error) -> {
            if (error != null) {
                context.getPlugin().getLogger().severe("[KoTH] Could not load pending rewards: " + error.getMessage());
            }
        });

        claimMenus = new KothClaimMenuManager(context, rewardService);
        rewardMenus = new KothRewardMenuManager(context);
        listener = new KothListener(manager);
        Bukkit.getPluginManager().registerEvents(listener, context.getPlugin());
        Bukkit.getPluginManager().registerEvents(rewardMenus, context.getPlugin());
        Bukkit.getPluginManager().registerEvents(claimMenus, context.getPlugin());

        context.registerService(KothManager.class, manager);
        context.registerService(KothScheduleManager.class, schedules);
        MessageManager messages = context.getService(MessageManager.class);
        context.registerCommand(new KothCommand(manager, schedules, rewardMenus, claimMenus, messages));

        placeholders = context.getService(PlaceholderManager.class);
        registerPlaceholder("koth_name", player -> latestName());
        registerPlaceholder("koth_capper", player -> latestCapper());
        registerPlaceholder("koth_clan_name", player -> latestClan(context));
        registerPlaceholder("koth_clan_tag", player -> latestClanPlaceholder(context, "%gdib_clans_tag%"));
        registerPlaceholder("koth_clan_display", player -> latestClanPlaceholder(context, "%gdib_clans_display%"));
        registerPlaceholder("koth_clan_tab", player -> latestClanPlaceholder(context, "%gdib_clans_tab%"));
        registerPlaceholder("koth_coords", player -> latestCoordinates());
        registerPlaceholder("koth_capture_time", player -> latestCaptureTime());
        registerPlaceholder("koth_max_time", player -> latestMaxTime());

        context.runTimer(() -> {
            if (manager == null) return;
            manager.tick();
            schedules.checkDue(manager);
            manager.refreshIntegrations();
            rewardService.expire();
        }, 1L, 20L);

        context.getPlugin().getLogger().info("[KoTH] Arena and capture engine initialized.");
    }

    private void registerPlaceholder(String key, Function<Player, String> provider) {
        placeholders.register(key, provider);
        ownedPlaceholders.add(key);
    }

    private String latestName() {
        KothEvent event = manager.getLatestEvent();
        return event == null ? "None" : event.definition.getName();
    }

    private String latestCapper() {
        KothEvent event = manager.getLatestEvent();
        if (event == null || event.capturer == null) return "&cNone";
        Player player = Bukkit.getPlayer(event.capturer);
        return player == null ? "&cNone" : player.getName();
    }

    private String latestClan(ModuleContext context) {
        KothEvent event = manager.getLatestEvent();
        if (event == null || event.capturer == null) return "&cNone";
        me.gdib.core.modules.clans.service.ClanService clans = context
                .getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
        if (clans == null || !clans.getClanByMember(event.capturer).isPresent()) return "&cNone";
        Player capturer = Bukkit.getPlayer(event.capturer);
        if (capturer == null) return "&cNone";
        return clans.getClanByMember(event.capturer).get().getName();
    }

    private String latestClanPlaceholder(ModuleContext context, String placeholder) {
        KothEvent event = manager.getLatestEvent();
        if (event == null || event.capturer == null) return "&cNone";
        me.gdib.core.modules.clans.service.ClanService clans = context
                .getOptionalService(me.gdib.core.modules.clans.service.ClanService.class).orElse(null);
        if (clans == null || !clans.getClanByMember(event.capturer).isPresent()) return "&cNone";
        Player capturer = Bukkit.getPlayer(event.capturer);
        return capturer == null ? "&cNone" : manager.parsePlaceholders(capturer, placeholder);
    }

    private String latestCoordinates() {
        KothEvent event = manager.getLatestEvent();
        org.bukkit.Location center = event == null ? null : event.definition.getCenter();
        return center == null ? "None"
                : center.getBlockX() + ", " + center.getBlockY() + ", " + center.getBlockZ();
    }

    private String latestCaptureTime() {
        KothEvent event = manager.getLatestEvent();
        if (event == null) return "00:00";
        long seconds = event.capturer == null ? event.captureSeconds
                : Math.max(0L, (event.captureEndsAt - System.currentTimeMillis() + 999L) / 1000L);
        return format(seconds);
    }

    private String latestMaxTime() {
        KothEvent event = manager.getLatestEvent();
        if (event == null) return "00:00";
        long seconds = Math.max(0L, (event.endsAt - System.currentTimeMillis() + 999L) / 1000L);
        return format(seconds);
    }

    private String format(long seconds) {
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        long remainingSeconds = seconds % 60L;
        return hours > 0
                ? String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, remainingSeconds)
                : String.format(Locale.ROOT, "%02d:%02d", minutes, remainingSeconds);
    }

    @Override
    public void onDisable(ModuleContext context) {
        if (manager != null) manager.stopAllSilently();
        if (listener != null) {
            HandlerList.unregisterAll(listener);
            listener = null;
        }
        if (rewardMenus != null) {
            rewardMenus.shutdown();
            HandlerList.unregisterAll(rewardMenus);
            rewardMenus = null;
        }
        if (claimMenus != null) {
            claimMenus.shutdown();
            HandlerList.unregisterAll(claimMenus);
            claimMenus = null;
        }
        if (placeholders != null) {
            for (String key : ownedPlaceholders) placeholders.unregister(key);
        }
        ownedPlaceholders.clear();
        context.unregisterService(KothManager.class);
        context.unregisterService(KothScheduleManager.class);
        manager = null;
        schedules = null;
        rewardService = null;
        claimMenus = null;
        placeholders = null;
    }
}
