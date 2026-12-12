package me.gdib.core.modules.stats;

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
import me.gdib.core.modules.stats.command.LeaderboardCommand;
import me.gdib.core.modules.stats.command.StatsAdminCommand;
import me.gdib.core.modules.stats.command.StatsCommand;
import me.gdib.core.modules.stats.config.LevelsConfig;
import me.gdib.core.modules.stats.config.StatsConfig;
import me.gdib.core.modules.stats.listener.StatsListener;
import me.gdib.core.modules.stats.service.StatsService;
import me.gdib.core.modules.stats.storage.StatsRepository;

/** PvP statistics, experience progression, and top-10 leaderboards. */
public final class StatsModule extends AbstractModule {
	private static final String[] PLACEHOLDERS = { "gdib_kills", "gdib_deaths", "gdib_assists", "gdib_killstreak",
			"gdib_best_killstreak", "gdib_kdr", "gdib_level", "gdib_next_level", "gdib_level_progress",
			"gdib_level_progress_bar", "gdib_xp", "gdib_level_xp", "gdib_level_xp_required", "gdib_xp_to_next",
			"gdib_level_tag" };

	private static final String[] LEADERBOARD_TYPES = { "kills", "deaths", "assists", "kdr", "killstreak",
			"best-killstreak", "level", "xp" };

	private StatsConfig configuration;
	private LevelsConfig levelsConfiguration;
	private StatsService statsService;
	private StatsListener listener;
	private PlaceholderManager placeholders;
	private final java.util.List<String> ownedPlaceholders = new java.util.ArrayList<>();

	public StatsModule() {
		super(new ModuleDescriptor("stats", "PvP statistics, experience progression and leaderboards.", Arrays.asList(),
				true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		configuration = StatsConfig.load(context.getModuleConfig().getConfig(),
				warning -> context.getPlugin().getLogger().warning("[Stats] " + warning));

		ConfigManager configManager = context.getService(ConfigManager.class);
		levelsConfiguration = LevelsConfig.load(configManager.loadConfig("modules/stats/levels.yml"),
				warning -> context.getPlugin().getLogger().warning("[Stats] " + warning));

		MessageManager messages = context.getService(MessageManager.class);
		placeholders = context.getService(PlaceholderManager.class);
		statsService = new StatsService(new StatsRepository(context.getService(StorageManager.class)), configuration,
				levelsConfiguration, messages);
		context.registerService(StatsService.class, statsService);

		registerPlaceholders();
		context.registerCommand(new StatsCommand(statsService, messages, placeholders));
		context.registerCommand(new StatsAdminCommand(statsService, messages));
		context.registerCommand(new LeaderboardCommand(statsService, configuration, messages));

		listener = new StatsListener(statsService);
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
								.severe("[Stats] Could not load player records: " + error.getMessage());
						return;
					}
					service.completeLoad(loaded);
				});
			} catch (RuntimeException exception) {
				context.getPlugin().getLogger()
						.warning("[Stats] Could not complete initial data loading: " + exception.getMessage());
			}
		});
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
