package me.gdib.core.modules.staffmode;

import java.util.Arrays;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.configuration.file.FileConfiguration;
import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.kernel.*;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;
import me.gdib.core.modules.staffmode.command.*;
import me.gdib.core.modules.staffmode.listener.StaffModeListener;
import me.gdib.core.modules.staffmode.listener.StaffModeInteractionListener;
import me.gdib.core.modules.staffmode.listener.StaffModeInventoryListener;
import me.gdib.core.modules.staffmode.listener.StaffModeProtectionListener;
import me.gdib.core.modules.staffmode.listener.StaffListGUI;
import me.gdib.core.modules.staffmode.service.*;
import me.gdib.core.modules.worlds.service.WorldsService;
import me.gdib.core.modules.tab.layout.TabLayoutUpdater;

/** StaffMode and its staff utilities. */
public final class StaffModeModule extends AbstractModule {
	private StaffModeService staffMode;
	private StaffVanishService vanish;
	private StaffSocialSpyService socialSpy;
	private StaffFreezeService freeze;
	private StaffModeListener listener;
	private StaffInspectManager inspectManager;
	private StaffListGUI staffListGUI;
	private StaffModeInteractionListener interactionListener;
	private StaffModeProtectionListener protectionListener;
	private StaffModeInventoryListener inventoryListener;
	private StaffChatCommand staffChat;
	private PlaceholderManager placeholders;

	public StaffModeModule() {
		super(new ModuleDescriptor("staffmode", "StaffMode, staff utilities and moderation tools.",
				Arrays.asList("scoreboard"), true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		ConfigManager configs = context.getService(ConfigManager.class);
		MessageManager messages = context.getService(MessageManager.class);
		FileConfiguration moduleConfig = context.getModuleConfig().getConfig();
		FileConfiguration itemConfig = configs.loadConfig("modules/staffmode/items.yml");
		StaffItemManager items = new StaffItemManager(itemConfig, context.getPlugin().getLogger());
		ScoreboardContextService scoreboard = context.getOptionalService(ScoreboardContextService.class).orElse(null);
		TabLayoutUpdater tabLayoutUpdater = context.getOptionalService(TabLayoutUpdater.class).orElse(null);
		vanish = new StaffVanishService(items, messages, scoreboard, tabLayoutUpdater);
		socialSpy = new StaffSocialSpyService(messages, scoreboard);
		freeze = new StaffFreezeService();
		staffMode = new StaffModeService(context, scoreboard, items, vanish);
		staffChat = new StaffChatCommand(messages, scoreboard, context.getService(me.gdib.core.common.text.PlayerTextFormatService.class));
		WorldsService worlds = context.getOptionalService(WorldsService.class).orElse(null);
		CombatService combat = context.getOptionalService(CombatService.class).orElse(null);
		StaffRandomTeleportService randomTeleport = new StaffRandomTeleportService(staffMode, vanish, worlds, combat,
				messages);
		inspectManager = new StaffInspectManager(context, messages, moduleConfig);
		Bukkit.getPluginManager().registerEvents(inspectManager, context.getPlugin());
		listener = new StaffModeListener(context, staffMode, items, vanish, socialSpy, freeze, staffChat, messages,
				moduleConfig);
		Bukkit.getPluginManager().registerEvents(listener, context.getPlugin());
		staffListGUI = new StaffListGUI(staffMode, vanish, socialSpy, staffChat, messages, worlds, combat,
				moduleConfig);
		Bukkit.getPluginManager().registerEvents(staffListGUI, context.getPlugin());
		interactionListener = new StaffModeInteractionListener(staffMode, items, vanish, freeze, messages, worlds,
				combat, randomTeleport, inspectManager, staffListGUI);
		Bukkit.getPluginManager().registerEvents(interactionListener, context.getPlugin());
		inventoryListener = new StaffModeInventoryListener(context, inspectManager, staffMode, items, vanish, freeze,
				moduleConfig);
		Bukkit.getPluginManager().registerEvents(inventoryListener, context.getPlugin());
		protectionListener = new StaffModeProtectionListener(staffMode, vanish, freeze, items, messages);
		Bukkit.getPluginManager().registerEvents(protectionListener, context.getPlugin());

		context.registerService(StaffModeService.class, staffMode);
		context.registerService(StaffVanishService.class, vanish);
		context.registerService(StaffSocialSpyService.class, socialSpy);
		context.registerService(StaffFreezeService.class, freeze);
		placeholders = context.getService(PlaceholderManager.class);
		placeholders.register("staff_online", player -> Integer
				.toString((int) Bukkit.getOnlinePlayers().stream().filter(p -> p.hasPermission("gdib.staff")).count()));
		placeholders.register("staffchat-status", player -> status(messages, staffChat.isEnabled(player)));
		placeholders.register("vanish-status", player -> status(messages, vanish.isVanished(player)));
		placeholders.register("socialspy-status", player -> status(messages, socialSpy.isEnabled(player)));
		placeholders.register("staffmode-status", player -> status(messages, staffMode.isInStaffMode(player)));
		context.registerCommand(new StaffModeToggleCommand(staffMode, "staffmode", messages, combat));
		context.registerCommand(new StaffModeToggleCommand(staffMode, "modmode", messages, combat));
		context.registerCommand(staffChat);
		context.registerCommand(new SocialSpyCommand(socialSpy));
		context.registerCommand(new VanishCommand(vanish, combat, messages));
		context.registerCommand(new FreezeCommand(freeze, messages));
		context.registerCommand(new RandomTpCommand(randomTeleport));
		context.registerCommand(new InspectCommand(inspectManager, messages));
		context.getPlugin().getLogger().info("StaffMode initialized. Enabled items: " + items.getActiveItemCount());
	}

	private String status(MessageManager messages, boolean enabled) {
		return messages.get(enabled ? "status.enabled" : "status.disabled");
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (staffMode != null)
			staffMode.restoreAll();
		if (freeze != null)
			freeze.clearAll();
		if (vanish != null)
			vanish.clear();
		if (socialSpy != null)
			socialSpy.clear();
		if (staffChat != null)
			staffChat.clear();
		if (inspectManager != null) {
			inspectManager.shutdown();
			HandlerList.unregisterAll(inspectManager);
			inspectManager = null;
		}
		if (listener != null) {
			HandlerList.unregisterAll(listener);
			listener = null;
		}
		if (staffListGUI != null) {
			HandlerList.unregisterAll(staffListGUI);
			staffListGUI = null;
		}
		if (interactionListener != null) {
			HandlerList.unregisterAll(interactionListener);
			interactionListener = null;
		}
		if (inventoryListener != null) {
			HandlerList.unregisterAll(inventoryListener);
			inventoryListener = null;
		}
		if (protectionListener != null) {
			HandlerList.unregisterAll(protectionListener);
			protectionListener = null;
		}
		context.unregisterService(StaffModeService.class);
		context.unregisterService(StaffVanishService.class);
		context.unregisterService(StaffSocialSpyService.class);
		context.unregisterService(StaffFreezeService.class);
		if (placeholders != null) {
			for (String key : Arrays.asList("staff_online", "staffchat-status", "vanish-status", "socialspy-status",
					"staffmode-status"))
				placeholders.unregister(key);
			placeholders = null;
		}
		staffMode = null;
		vanish = null;
		socialSpy = null;
		freeze = null;
		listener = null;
		staffChat = null;
	}
}
