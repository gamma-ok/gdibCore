package me.gdib.core;

import java.util.logging.Level;

import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.kernel.CoreContext;
import me.gdib.core.economy.EconomyManager;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.economy.command.BalanceCommand;
import me.gdib.core.economy.command.PayCommand;
import me.gdib.core.economy.command.BaltopCommand;
import me.gdib.core.economy.command.EconomyAdminCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.tab.TabModule;
import me.gdib.core.modules.scoreboard.ScoreboardModule;
import me.gdib.core.modules.cooldowns.CooldownsModule;
import me.gdib.core.modules.spawn.SpawnModule;
import me.gdib.core.modules.combat.CombatModule;
import me.gdib.core.modules.worlds.WorldsModule;
import me.gdib.core.modules.staffmode.StaffModeModule;
import me.gdib.core.modules.lunarclient.LunarClientModule;
import me.gdib.core.modules.koth.KothModule;
import me.gdib.core.modules.statistics.StatisticModule;
import me.gdib.core.modules.clans.ClansModule;
import me.gdib.core.modules.chat.ChatModule;
import me.gdib.core.modules.itemcleaner.ItemCleanerModule;
import me.gdib.core.modules.milestones.MilestonesModule;
import me.gdib.core.utilities.UtilitiesManager;
import me.gdib.core.common.combat.AntiFarmingService;
import org.bukkit.event.HandlerList;
import me.gdib.core.common.command.CommandManager;
import me.gdib.core.common.command.GdibInfoCommand;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.placeholder.ServerPlaceholderRegistrar;
import me.gdib.core.common.placeholder.ServerTpsMonitor;
import me.gdib.core.common.scheduler.SchedulerManager;

public class CorePlugin extends JavaPlugin {

	private volatile CoreContext context;
	private ServerPlaceholderRegistrar serverPlaceholderRegistrar;
	private ServerTpsMonitor serverTpsMonitor;
	private UtilitiesManager utilitiesManager;
	private EconomyManager economyManager;
	private AntiFarmingService antiFarmingService;

	@Override
	public void onEnable() {

		getLogger().info("================================");
		getLogger().info("          gdibCore");
		getLogger().info("================================");

		try {

			getLogger().info("Initializing gdibCore...");

			// 1. Initialize the central context and shared services.
			context = new CoreContext(this);

			// Optional Vault integration is exposed through gdibCore's shared economy
			// contract.
			economyManager = new EconomyManager(this,
					context.getService(me.gdib.core.common.storage.StorageManager.class),
					context.getService(CoreConfig.class).getConfiguration().getString("economy-system", "DEFAULT"),
					context.getService(CoreConfig.class).getEconomyStartingBalance(),
					context.getService(MessageManager.class));
			context.registerService(EconomyService.class, economyManager);
			economyManager.start();

			getLogger().info("Shared services initialized.");
			getLogger().info("Module manager initialized.");

			// Register shared placeholders before modules start rendering TAB/Scoreboard.
			CoreConfig coreConfig = context.getService(CoreConfig.class);
			serverTpsMonitor = new ServerTpsMonitor(context.getService(SchedulerManager.class));
			serverTpsMonitor.start();
			serverPlaceholderRegistrar = new ServerPlaceholderRegistrar(this,
					context.getService(PlaceholderManager.class),
					coreConfig.getConfiguration().getString("settings.date-format", "dd MMM yyyy hh:mma"),
					serverTpsMonitor);
			serverPlaceholderRegistrar.register();

			// Register the root information command.
			context.getService(CommandManager.class).registerCommand(new GdibInfoCommand(this));
			context.getService(CommandManager.class)
					.registerCommand(new BalanceCommand(economyManager, context.getService(MessageManager.class)));
			context.getService(CommandManager.class).registerCommand(
					new PayCommand(this, economyManager, context.getService(MessageManager.class), coreConfig));
			context.getService(CommandManager.class)
					.registerCommand(new BaltopCommand(economyManager, context.getService(MessageManager.class)));
			context.getService(CommandManager.class).registerCommand(
					new EconomyAdminCommand(economyManager, context.getService(MessageManager.class), coreConfig));

			// Utilities are built into gdibCore and are not toggleable modules.
			utilitiesManager = new UtilitiesManager(context);
			utilitiesManager.enable();

			// Global PvP anti-farming is initialized before every progression module.
			antiFarmingService = new AntiFarmingService(this,
					context.getService(me.gdib.core.common.storage.StorageManager.class),
					context.getService(MessageManager.class), coreConfig.getConfiguration());
			context.registerService(AntiFarmingService.class, antiFarmingService);
			getServer().getPluginManager().registerEvents(antiFarmingService, this);

			// 2. Register available modules.
			registerModules();

			// 3. Enable modules according to the global configuration.
			context.getModuleManager().enableAll();

			getLogger().info("Module initialization completed.");
			getLogger().info("Enabled modules: " + context.getModuleManager().getEnabledModuleCount() + "/"
					+ context.getModuleManager().getModuleCount());

			getLogger().info("gdibCore has been enabled successfully!");

		} catch (Exception exception) {
			getLogger().log(Level.SEVERE, "An error occurred while initializing gdibCore.", exception);

			getServer().getPluginManager().disablePlugin(this);
		}
	}

	private void registerModules() {

		// Statistic registers its placeholders before TAB and Scoreboard initialize.
		context.getModuleManager().registerModule(new StatisticModule());

		// Clans owns clan identity and persistent clan aggregates.
		context.getModuleManager().registerModule(new ClansModule());

		// Milestones consumes the already-registered Statistics and Clans services.
		context.getModuleManager().registerModule(new MilestonesModule());

		// Existing module
		context.getModuleManager().registerModule(new TabModule());

		// Shared cooldown definitions and scoreboard presentation.
		context.getModuleManager().registerModule(new CooldownsModule());
		context.getModuleManager().registerModule(new ScoreboardModule());

		// Combat depends on Cooldowns and exposes the shared combat-state API.
		context.getModuleManager().registerModule(new CombatModule());

		// Spawn consumes CombatService when Combat is enabled, but remains usable
		// without Combat.
		context.getModuleManager().registerModule(new SpawnModule());

		// Global dropped-item cleanup.
		context.getModuleManager().registerModule(new ItemCleanerModule());

		// Global world access, protection and BuildMode.
		context.getModuleManager().registerModule(new WorldsModule());

		// StaffMode integrates with Scoreboard, Worlds and Combat shared services.
		context.getModuleManager().registerModule(new StaffModeModule());

		// Chat consumes the already-registered clan/statistic placeholders and is
		// registered after StaffMode so StaffChat can intercept its messages first.
		context.getModuleManager().registerModule(new ChatModule());

		// Lunar Client consumes TAB presentation and optional staff/world services.
		context.getModuleManager().registerModule(new LunarClientModule());

		// KoTH is registered after its optional Lunar Client and progression providers.
		context.getModuleManager().registerModule(new KothModule());
	}

	@Override
	public void onDisable() {

		getLogger().info("Disabling gdibCore...");

		if (serverTpsMonitor != null) {
			serverTpsMonitor.stop();
			serverTpsMonitor = null;
		}

		if (context != null) {

			if (antiFarmingService != null) {
				HandlerList.unregisterAll(antiFarmingService);
				context.getServiceRegistry().unregister(AntiFarmingService.class);
				antiFarmingService = null;
			}

			try {
				if (economyManager != null) {
					economyManager.shutdown();
					context.getServiceRegistry().unregister(EconomyService.class);
					economyManager = null;
				}

				if (utilitiesManager != null) {
					utilitiesManager.disable();
					utilitiesManager = null;
				}

				if (serverPlaceholderRegistrar != null) {
					serverPlaceholderRegistrar.unregister();
					serverPlaceholderRegistrar = null;
				}

				context.shutdown();

				getLogger().info("Core context shut down successfully.");

			} catch (Exception exception) {
				getLogger().log(Level.SEVERE, "An error occurred while shutting down gdibCore.", exception);

			} finally {

				context = null;
			}
		}

		getLogger().info("gdibCore has been disabled.");
	}

	public CoreContext getContext() {

		if (context == null) {
			throw new IllegalStateException("gdibCore has not been initialized.");
		}

		return context;
	}
}
