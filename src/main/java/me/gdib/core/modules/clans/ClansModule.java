package me.gdib.core.modules.clans;

import java.util.Collections;
import java.util.Map;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.PlayerTextFormatService;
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
		migrateLegacyProgressionConfig(context);
		configuration = ClansConfig.load(context.getModuleConfig().getConfig());
		context.registerService(ClansConfig.class, configuration);
		placeholders = context.getService(PlaceholderManager.class);
		registerPlaceholders();
		FileConfiguration ranksFile = configManager.loadConfig(RANKS_FILE);
		ranksConfiguration = ClanRanksConfig.load(ranksFile);

		ClanRepository repository = new ClanRepository(context.getService(StorageManager.class),
				context.getPlugin().getLogger());
		clanService = new ClanService(repository, context.getPlugin().getLogger(), context.getPlugin(),
				ranksConfiguration);
		context.registerService(ClanService.class, clanService);
		rallyService = new me.gdib.core.modules.clans.service.ClanRallyService(context.getPlugin());
		context.registerService(me.gdib.core.modules.clans.service.ClanRallyService.class, rallyService);
		MessageManager messages = context.getService(MessageManager.class);
		chatListener = new me.gdib.core.modules.clans.listener.ClanChatListener(clanService, configuration, messages,
                context.getService(PlayerTextFormatService.class));
		context.getPlugin().getServer().getPluginManager().registerEvents(chatListener, context.getPlugin());
		clanCommand = new ClanCommand(clanService, context.getService(EconomyService.class), configuration,
				context.getService(CoreConfig.class), ranksConfiguration, messages, chatListener,
				() -> context.getOptionalService(StatsService.class).orElse(null), rallyService);
		context.registerCommand(clanCommand);
		clanAdminCommand = new ClanAdminCommand(clanService, ranksConfiguration, configuration,
				context.getService(CoreConfig.class), messages, chatListener, rallyService);
		context.registerCommand(clanAdminCommand);
		combatProtectionListener = new ClanCombatProtectionListener(clanService, configuration, messages);
		context.getPlugin().getServer().getPluginManager().registerEvents(combatProtectionListener,
				context.getPlugin());
		progressionListener = new me.gdib.core.modules.clans.listener.ClanProgressionListener(clanService,
				configuration, messages, context.getService(me.gdib.core.common.combat.AntiFarmingService.class));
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
						context.getPlugin().getLogger()
								.severe("[Clans] Could not load clan records: " + rootMessage(error));
						return;
					}
					int count = service.completeLoad(loaded == null ? Collections.emptyMap() : loaded);
					if (clanCommand != null)
						clanCommand.schedulePendingInvitationExpirations();
					context.getPlugin().getLogger().info("[Clans] Loaded " + count + " clan record(s).");
				});
			} catch (RuntimeException exception) {
				context.getPlugin().getLogger()
						.warning("[Clans] Could not complete initial data loading: " + exception.getMessage());
			}
		});
	}

	private void migrateLegacyProgressionConfig(ModuleContext context) {
		org.bukkit.configuration.file.FileConfiguration config = context.getModuleConfig().getConfig();
		boolean changed = config.contains("progression");
		if (!config.contains("experience.progression.base-xp")) {
			config.set("experience.progression.base-xp", config.getLong("progression.base-xp", 100L));
			changed = true;
		}
		if (!config.contains("experience.progression.increase-per-level")) {
			config.set("experience.progression.increase-per-level", config.getLong("progression.increase-per-level", 25L));
			changed = true;
		}
		if (!config.contains("experience.rewards.kill.xp")) {
			config.set("experience.rewards.kill.xp", config.getLong("progression.kill-xp", 25L));
			changed = true;
		}
		if (!config.contains("experience.rewards.koth-capture.xp")) {
			config.set("experience.rewards.koth-capture.xp", config.getLong("progression.koth-xp", 200L));
			changed = true;
		}
		if (!config.contains("experience.penalties.death.xp")) {
			config.set("experience.penalties.death.xp", config.getLong("progression.death-xp", 5L));
			changed = true;
		}
		config.set("progression", null);
		if (changed) {
			context.getModuleConfig().save();
			context.getPlugin().getLogger().info("[Clans] Migrated progression settings to the experience section.");
		}
	}


	@Override
	public void onDisable(ModuleContext context) {
		if (chatListener != null) {
			HandlerList.unregisterAll(chatListener);
			chatListener = null;
		}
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
				context.getPlugin().getLogger()
						.warning("[Clans] Could not unload config.yml: " + exception.getMessage());
			}
		}
		if (configManager != null && configManager.isLoaded(RANKS_FILE)) {
			try {
				configManager.saveConfig(RANKS_FILE);
				configManager.unloadConfig(RANKS_FILE);
			} catch (RuntimeException exception) {
				context.getPlugin().getLogger()
						.warning("[Clans] Could not unload ranks.yml: " + exception.getMessage());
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
		// Canonical singular identifiers.
		registerPlaceholder("gdib_clan_name", player -> {
			Clan clan = clanFor(player);
			return clan == null ? "&cNone" : clan.getName();
		});
		registerPlaceholder("gdib_clan_tag", player -> {
			Clan clan = clanFor(player);
			return clan == null || clan.getTag() == null || clan.getTag().trim().isEmpty()
					? "&cNone" : clan.getTag();
		});
		registerPlaceholder("gdib_clan_display", player -> {
			Clan clan = clanFor(player);
			if (clan == null)
				return "&cNone";
			return clan.getTag() == null || clan.getTag().trim().isEmpty() ? clan.getName() : clan.getTag();
		});
		registerPlaceholder("gdib_clan_level", player -> clanValue(player, clan -> String.valueOf(clan.getLevel())));
		registerPlaceholder("gdib_clan_xp", player -> clanValue(player, clan -> String.valueOf(clan.getLevelXp())));
		registerPlaceholder("gdib_clan_level_xp", player -> clanValue(player, clan -> String.valueOf(clan.getLevelXp())));
		registerPlaceholder("gdib_clan_next_level", player -> clanValue(player, clan -> String.valueOf(clan.getLevel() + 1)));
		registerPlaceholder("gdib_clan_level_xp_required", player -> clanValue(player, clan -> String.valueOf(clanXpRequired(clan))));
		registerPlaceholder("gdib_clan_xp_to_next", player -> clanValue(player, clan -> String.valueOf(Math.max(0L, clanXpRequired(clan) - clan.getLevelXp()))));
		registerPlaceholder("gdib_clan_level_progress", player -> clanValue(player, clan -> clanProgressPercent(clan)));
		registerPlaceholder("gdib_clan_level_progress_bar", player -> clanValue(player, clan -> clanProgressBar(clan)));

		// Backwards-compatible aliases for layouts that used the previous plural keys.
		registerPlaceholder("gdib_clans_name", player -> placeholderValue(player, "gdib_clan_name"));
		registerPlaceholder("gdib_clans_tag", player -> placeholderValue(player, "gdib_clan_tag"));
		registerPlaceholder("gdib_clans_display", player -> placeholderValue(player, "gdib_clan_display"));
		registerPlaceholder("gdib_clans_tab", this::clansTabDisplay);
	}

	private String clansTabDisplay(Player player) {
		if (configuration == null || !configuration.isTabDisplayEnabled())
			return "";
		Clan clan = clanFor(player);
		if (clan == null)
			return "";
		String display = clan.getTag() == null || clan.getTag().trim().isEmpty() ? clan.getName() : clan.getTag();
		if (display == null || display.isEmpty())
			return "";
		display = org.bukkit.ChatColor.translateAlternateColorCodes('&', display);
		String content = configuration.getTabContentColor() + display;
		if (!configuration.isTabBracketsEnabled())
			return content + org.bukkit.ChatColor.RESET + configuration.getTabDisplaySeparator();
		String openingColor = configuration.isTabBracketsInheritColor()
				? firstEffectiveColor(content) : configuration.getTabBracketColor();
		String closingColor = configuration.isTabBracketsInheritColor()
				? lastEffectiveColor(content) : configuration.getTabBracketColor();
		return openingColor + configuration.getTabBracketOpening() + content + closingColor
				+ configuration.getTabBracketClosing() + org.bukkit.ChatColor.RESET
				+ configuration.getTabDisplaySeparator();
	}

	private static String firstEffectiveColor(String text) {
		String active = org.bukkit.ChatColor.RESET.toString();
		for (int i = 0; i < text.length(); i++) {
			char current = text.charAt(i);
			if (current == org.bukkit.ChatColor.COLOR_CHAR && i + 1 < text.length()) {
				char code = Character.toLowerCase(text.charAt(++i));
				if (isColorCode(code) || code == 'r') active = "" + org.bukkit.ChatColor.COLOR_CHAR + code;
				continue;
			}
			return active;
		}
		return active;
	}

	private static String lastEffectiveColor(String text) {
		String active = org.bukkit.ChatColor.RESET.toString();
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) != org.bukkit.ChatColor.COLOR_CHAR || i + 1 >= text.length()) continue;
			char code = Character.toLowerCase(text.charAt(++i));
			if (isColorCode(code) || code == 'r') active = "" + org.bukkit.ChatColor.COLOR_CHAR + code;
		}
		return active;
	}

	private static boolean isColorCode(char code) {
		return (code >= '0' && code <= '9') || (code >= 'a' && code <= 'f');
	}

	private interface ClanValue { String get(Clan clan); }

	private String clanValue(Player player, ClanValue value) {
		Clan clan = clanFor(player);
		return clan == null ? "0" : value.get(clan);
	}

	private long clanXpRequired(Clan clan) {
		return me.gdib.core.common.progression.LevelProgression.requiredForNextLevel(
				clan.getLevel(), configuration.getBaseXp(), configuration.getIncreasePerLevel());
	}

	private String clanProgressPercent(Clan clan) {
		long required = clanXpRequired(clan);
		return String.valueOf(Math.min(100L, Math.round((double) clan.getLevelXp() * 100.0D / required)));
	}

	private String clanProgressBar(Clan clan) {
		int blocks = configuration.getProgressBarTotalBlocks();
		int filled = (int) Math.round(Double.parseDouble(clanProgressPercent(clan)) / 100.0D * blocks);
		StringBuilder bar = new StringBuilder();
		for (int i = 0; i < blocks; i++)
			bar.append(i < filled ? configuration.getProgressBarCompletedColor() : configuration.getProgressBarIncompleteColor())
					.append(configuration.getProgressBarIdentifier());
		return bar.toString();
	}

	private String placeholderValue(Player player, String key) {
		return placeholders.parse(player, "%" + key + "%");
	}

	private Clan clanFor(Player player) {
		return player == null || clanService == null || !clanService.isReady() ? null
				: clanService.getClanByMember(player.getUniqueId()).orElse(null);
	}

	private void registerPlaceholder(String key, java.util.function.Function<Player, String> provider) {
		if (placeholders.isRegistered(key))
			throw new IllegalStateException("Placeholder is already registered: " + key);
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

	public ClansConfig getConfiguration() {
		return configuration;
	}

	public ClanRanksConfig getRanksConfiguration() {
		return ranksConfiguration;
	}

	private static String rootMessage(Throwable error) {
		Throwable cause = error;
		while (cause.getCause() != null)
			cause = cause.getCause();
		return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
	}
}
