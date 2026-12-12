package me.gdib.core.modules.statistics;

import java.util.Arrays;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.PluginManager;
import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.statistics.command.LeaderboardCommand;
import me.gdib.core.modules.statistics.command.StatsAdminCommand;
import me.gdib.core.modules.statistics.command.StatsCommand;
import me.gdib.core.modules.statistics.config.LevelsConfig;
import me.gdib.core.modules.statistics.config.StatsConfig;
import me.gdib.core.modules.statistics.listener.StatsListener;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.modules.statistics.storage.StatsRepository;

/** PvP statistics, experience progression, and top-10 leaderboards. */
public final class StatisticModule extends AbstractModule {
	private static final String[] PLACEHOLDERS = { "gdib_kills", "gdib_deaths", "gdib_assists", "gdib_killstreak",
			"gdib_best_killstreak", "gdib_kdr", "gdib_level", "gdib_next_level", "gdib_level_progress",
			"gdib_level_progress_bar", "gdib_xp", "gdib_level_xp", "gdib_level_xp_required", "gdib_xp_to_next",
			"gdib_level_tag", "gdib_playtime" };

	private static final String[] LEADERBOARD_TYPES = { "kills", "deaths", "assists", "kdr", "killstreak",
			"best-killstreak", "level", "xp" };

	private StatsConfig configuration;
	private LevelsConfig levelsConfiguration;
	private StatsService statsService;
	private StatsListener listener;
	private PlaceholderManager placeholders;
	private StatisticPlaceholderExpansion placeholderExpansion;
	private final java.util.List<String> ownedPlaceholders = new java.util.ArrayList<>();

	public StatisticModule() {
		super(new ModuleDescriptor("statistic", "PvP statistics, experience progression and leaderboards.", Arrays.asList(),
				true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		migrateLegacyConfiguration(context);
		configuration = StatsConfig.load(context.getModuleConfig().getConfig(),
				warning -> context.getPlugin().getLogger().warning("[Statistic] " + warning));

		ConfigManager configManager = context.getService(ConfigManager.class);
		levelsConfiguration = LevelsConfig.load(configManager.loadConfig("modules/statistic/levels.yml"),
				warning -> context.getPlugin().getLogger().warning("[Statistic] " + warning));

		MessageManager messages = context.getService(MessageManager.class);
		placeholders = context.getService(PlaceholderManager.class);
		statsService = new StatsService(new StatsRepository(context.getService(StorageManager.class)), configuration,
				levelsConfiguration, messages);
		context.registerService(StatsService.class, statsService);

		registerPlaceholders();
		if (context.getPlugin().getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
			placeholderExpansion = new StatisticPlaceholderExpansion(context.getPlugin(), statsService);
			if (placeholderExpansion.register()) {
				context.getPlugin().getLogger().info("[Statistic] PlaceholderAPI expansion registered.");
			} else {
				context.getPlugin().getLogger().warning("[Statistic] Could not register PlaceholderAPI expansion.");
				placeholderExpansion = null;
			}
		}
		context.registerCommand(new StatsCommand(statsService, messages, placeholders));
		context.registerCommand(new StatsAdminCommand(statsService, messages));
		context.registerCommand(new LeaderboardCommand(statsService, configuration, messages));

		listener = new StatsListener(statsService);
		context.runTimer(statsService::savePlaytimeSnapshots, 1200L, 1200L);
		PluginManager pluginManager = context.getPlugin().getServer().getPluginManager();
		pluginManager.registerEvents(listener, context.getPlugin());

		// Storage I/O runs asynchronously. All in-memory state and Bukkit access are
		// initialized back on the primary thread when the initial snapshot is ready.
		StatsService service = statsService;
		service.load().whenComplete((loaded, error) -> {
			try {
				context.runSync(() -> {
					if (statsService != service)
						return;
					if (error != null) {
						context.getPlugin().getLogger()
								.severe("[Statistic] Could not load player records: " + error.getMessage());
						return;
					}
					service.completeLoad(loaded);
				});
			} catch (RuntimeException exception) {
				context.getPlugin().getLogger()
						.warning("[Statistic] Could not complete initial data loading: " + exception.getMessage());
			}
		});
	}

	private void migrateLegacyConfiguration(ModuleContext context) {
		java.io.File dataFolder = context.getPlugin().getDataFolder();
		java.io.File legacyDirectory = new java.io.File(dataFolder, "modules/stats");
		java.io.File currentDirectory = new java.io.File(dataFolder, "modules/statistic");
		if (!legacyDirectory.isDirectory())
			return;
		if (!currentDirectory.exists() && !currentDirectory.mkdirs()) {
			context.getPlugin().getLogger().warning("[Statistic] Could not create modules/statistic directory.");
			return;
		}
		for (String fileName : new String[] { "config.yml", "levels.yml" }) {
			java.io.File legacyFile = new java.io.File(legacyDirectory, fileName);
			java.io.File currentFile = new java.io.File(currentDirectory, fileName);
			if (!legacyFile.isFile() || currentFile.exists())
				continue;
			try {
				java.nio.file.Files.copy(legacyFile.toPath(), currentFile.toPath());
				context.getPlugin().getLogger().info("[Statistic] Migrated modules/stats/" + fileName
						+ " to modules/statistic/" + fileName + ".");
			} catch (java.io.IOException exception) {
				context.getPlugin().getLogger().warning("[Statistic] Could not migrate " + fileName + ": "
						+ exception.getMessage());
			}
		}
	}

	private void registerPlaceholders() {
		for (String key : PLACEHOLDERS) {
			registerPlaceholder(key, player -> {
				String placeholder = key.substring("gdib_".length());
				return statsService == null ? "0" : statsService.getPlaceholder(player, placeholder);
			});
		}

		// Register the finite top-10 placeholder set. All entries resolve through
		// the same cached leaderboard snapshots used by /leaderboard.
		for (String type : LEADERBOARD_TYPES) {
			for (int position = 1; position <= 10; position++) {
				final int rank = position;
				registerPlaceholder("gdib_top_" + type + "_" + rank + "_name", player -> statsService == null ? "---"
						: statsService.getLeaderboardPlaceholder(type, rank, "name"));
				registerPlaceholder("gdib_top_" + type + "_" + rank + "_value", player -> statsService == null ? "0"
						: statsService.getLeaderboardPlaceholder(type, rank, "value"));
			}
		}
	}

	private void registerPlaceholder(String key,
			java.util.function.Function<org.bukkit.entity.Player, String> provider) {
		if (placeholders.isRegistered(key)) {
			throw new IllegalStateException("Placeholder is already registered: " + key);
		}
		placeholders.register(key, provider);
		ownedPlaceholders.add(key);
	}

	private void unregisterPlaceholders() {
		if (placeholders == null)
			return;
		for (String key : ownedPlaceholders)
			placeholders.unregister(key);
		ownedPlaceholders.clear();
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (listener != null) {
			HandlerList.unregisterAll(listener);
			listener = null;
		}
		unregisterPlaceholders();
		if (placeholderExpansion != null) {
			placeholderExpansion.unregister();
			placeholderExpansion = null;
		}
		if (statsService != null) {
			statsService.shutdown();
			context.unregisterService(StatsService.class);
			statsService = null;
		}
		configuration = null;
		levelsConfiguration = null;
		placeholders = null;
	}
}
