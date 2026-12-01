package me.gdib.core.modules.tab;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import org.bukkit.entity.Player;

import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.player.PlayerManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;

import me.gdib.core.modules.tab.animation.TabAnimationLoader;
import me.gdib.core.modules.tab.animation.TabAnimationManager;
import me.gdib.core.modules.tab.animation.TabPlaceholderResolver;

import me.gdib.core.modules.tab.config.HeaderFooterConfig;
import me.gdib.core.modules.tab.config.TabConfig;
import me.gdib.core.modules.tab.config.TabSkinsConfig;

import me.gdib.core.modules.tab.headerfooter.HeaderFooterFormatter;
import me.gdib.core.modules.tab.headerfooter.HeaderFooterListener;
import me.gdib.core.modules.tab.headerfooter.HeaderFooterManager;
import me.gdib.core.modules.tab.headerfooter.HeaderFooterService;
import me.gdib.core.modules.tab.headerfooter.HeaderFooterUpdater;

import me.gdib.core.modules.tab.layout.TabLayoutBuilder;
import me.gdib.core.modules.tab.layout.TabLayoutManager;
import me.gdib.core.modules.tab.layout.TabLayoutUpdater;
import me.gdib.core.modules.tab.layout.TabPlayerAssignmentManager;
import me.gdib.core.modules.tab.layout.TabPlayerGroupAssignmentManager;
import me.gdib.core.modules.tab.layout.TabPlayerGroupAutoAssignmentManager;
import me.gdib.core.modules.tab.layout.TabPlayerGroupResolver;
import me.gdib.core.modules.tab.layout.TabSkinTextureManager;

import me.gdib.core.modules.tab.layout.config.TabLayoutConfig;
import me.gdib.core.modules.tab.layout.config.TabSkinTextureLoader;
import me.gdib.core.modules.tab.layout.listener.TabLayoutListener;

import me.gdib.core.modules.tab.packet.TabLayoutPacketAdapter;
import me.gdib.core.modules.tab.packet.TabPacketAdapter;
import me.gdib.core.modules.tab.packet.v1_8_R3.V1_8_R3TabLayoutFactory;
import me.gdib.core.modules.tab.packet.v1_8_R3.V1_8_R3TabPacketAdapter;
import me.gdib.core.modules.tab.packet.v1_8_R3.V1_8_R3TabPresentationFactory;
import me.gdib.core.modules.tab.packet.v1_8_R3.V1_8_R3TabTeamProperties;

import me.gdib.core.modules.tab.placeholder.TabPlaceholderRegistrar;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;

import me.gdib.core.modules.tab.presentation.TabDisplayNameResolver;
import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupAssignmentManager;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationProperties;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;
import me.gdib.core.modules.tab.presentation.TabPresentationUpdater;
import me.gdib.core.modules.tab.presentation.config.TabGroupsConfig;
import me.gdib.core.modules.tab.presentation.integration.LuckPermsGroupProviderFactory;
import me.gdib.core.modules.tab.presentation.listener.TabPresentationListener;

import me.gdib.core.modules.tab.skin.MineSkinApiClient;
import me.gdib.core.modules.tab.skin.MineSkinConfig;
import me.gdib.core.modules.tab.skin.MineSkinResponseParser;
import me.gdib.core.modules.tab.skin.MineSkinService;
import me.gdib.core.modules.tab.skin.MineSkinSkinLoader;
import me.gdib.core.modules.tab.skin.TabSkinTextureService;

import me.gdib.core.modules.tab.belowname.BelowNameObjectiveManager;
import me.gdib.core.modules.tab.belowname.BelowNameObjectiveUpdater;
import me.gdib.core.modules.tab.belowname.BelowNameObjectiveListener;
import me.gdib.core.modules.tab.belowname.config.BelowNameObjectiveConfig;
import me.gdib.core.modules.tab.belowname.packet.v1_8_R3.V1_8_R3BelowNamePacketAdapter;

public final class TabModule extends AbstractModule {

	// Internal update intervals (milliseconds).
	private static final long HEADER_FOOTER_UPDATE_INTERVAL = 50L;
	private static final long PRESENTATION_UPDATE_INTERVAL = 500L;
	private static final long PLAYER_INFO_UPDATE_INTERVAL = 500L;
	private static final long LAYOUT_UPDATE_INTERVAL = 500L;
	private static final long BELOWNAME_UPDATE_INTERVAL = 20L;

	// General configuration.
	private TabConfig tabConfig;
	private TabSkinsConfig skinsConfig;

	// Shared services.
	private PlayerManager playerManager;
	private PlaceholderManager placeholderManager;

	// Animations.
	private TabAnimationManager animationManager;

	// Header and Footer.
	private HeaderFooterConfig headerFooterConfig;
	private HeaderFooterManager headerFooterManager;
	private HeaderFooterFormatter headerFooterFormatter;
	private HeaderFooterService headerFooterService;
	private HeaderFooterUpdater headerFooterUpdater;
	private HeaderFooterListener headerFooterListener;

	// Header and Footer packet adapter.
	private TabPacketAdapter packetAdapter;

	// Internal placeholders.
	private TabPlaceholderRegistrar placeholderRegistrar;
	private TabPlaceholderService tabPlaceholderService;

	// Layout configuration.
	private TabLayoutConfig layoutConfig;
	private TabLayoutManager layoutManager;

	// Layout player assignments.
	private TabPlayerAssignmentManager assignmentManager;
	private TabPlayerGroupAssignmentManager groupAssignmentManager;
	private TabPlayerGroupResolver groupResolver;
	private TabPlayerGroupAutoAssignmentManager groupAutoAssignmentManager;

	// Layout validation warnings.
	private final Set<String> warnedInvalidLayoutProperties = new HashSet<>();

	// BelowName objective.
	private BelowNameObjectiveConfig belowNameObjectiveConfig;
	private BelowNameObjectiveManager belowNameObjectiveManager;
	private BelowNameObjectiveUpdater belowNameObjectiveUpdater;
	private BelowNameObjectiveListener belowNameObjectiveListener;

	// Textures.
	private TabSkinTextureManager textureManager;
	private TabSkinTextureLoader textureLoader;
	private TabSkinTextureService textureService;

	// MineSkin.
	private MineSkinConfig mineSkinConfig;
	private MineSkinApiClient mineSkinApiClient;
	private MineSkinResponseParser mineSkinResponseParser;
	private MineSkinService mineSkinService;
	private MineSkinSkinLoader mineSkinSkinLoader;

	// Layout builder and packet adapter.
	private TabLayoutBuilder layoutBuilder;
	private TabLayoutPacketAdapter layoutPacketAdapter;

	// Layout updater and listener.
	private TabLayoutUpdater layoutUpdater;
	private TabLayoutListener layoutListener;

	// Presentation groups.
	private TabGroupsConfig groupsConfig;
	private TabPresentationGroupAssignmentManager presentationAssignmentManager;
	private TabPresentationGroupResolver presentationGroupResolver;
	private TabGroupMembershipProvider luckPermsGroupProvider;
	private TabDisplayNameResolver displayNameResolver;

	// Standalone presentation (used when Layout is disabled).
	private TabPresentationSynchronizer presentationSynchronizer;
	private TabPresentationUpdater presentationUpdater;
	private TabPresentationListener presentationListener;

	// PlayerInfo presentation (independent of Layout).
	private TabPresentationSynchronizer playerInfoSynchronizer;
	private TabPresentationUpdater playerInfoUpdater;
	private TabPresentationListener playerInfoListener;

	public TabModule() {
		super(new ModuleDescriptor("tab", "Custom tab list management system.", java.util.List.of(), true));
	}

	@Override
	public void onEnable(ModuleContext context) throws Exception {

		Objects.requireNonNull(context, "ModuleContext cannot be null");

		context.getPlugin().getLogger().info("Initializing TAB module...");

		// 1. Load general TAB configuration.
		tabConfig = new TabConfig(context);

		// 2. Load TAB skins configuration.
		skinsConfig = new TabSkinsConfig(context);

		// 3. Obtain shared services.
		placeholderManager = context.getService(PlaceholderManager.class);
		playerManager = context.getService(PlayerManager.class);

		// 4. Initialize presentation groups.
		initializePresentationGroups(context);

		// 5. Register TAB internal placeholders.
		placeholderRegistrar = new TabPlaceholderRegistrar(placeholderManager, playerManager);
		placeholderRegistrar.register();

		// 6. Initialize the shared placeholder service.
		tabPlaceholderService = new TabPlaceholderService(placeholderManager);

		if (tabPlaceholderService.isPlaceholderApiEnabled()) {
			context.getPlugin().getLogger().info("PlaceholderAPI integration initialized successfully.");
		} else {
			context.getPlugin().getLogger().info("PlaceholderAPI not detected. Using internal placeholders only.");
		}

		// 7. Initialize the shared display name resolver.
		TextFormatter textFormatter = context.getService(TextFormatter.class);

		displayNameResolver = new TabDisplayNameResolver(presentationGroupResolver, tabPlaceholderService,
				textFormatter);

		// 8. Initialize animations.
		animationManager = new TabAnimationManager(context);

		TabAnimationLoader animationLoader = new TabAnimationLoader(context, animationManager);
		animationLoader.load();
		animationManager.startAll();

		// 9. Initialize Header and Footer packet adapter.
		packetAdapter = new V1_8_R3TabPacketAdapter();

		// 10. Load Header and Footer configuration.
		headerFooterConfig = new HeaderFooterConfig(context);

		if (headerFooterConfig.isEnabled()) {
			initializeHeaderFooter(context);
		} else {
			context.getPlugin().getLogger().info("Header and Footer are disabled.");
		}

		// 11. Initialize custom Layout if enabled.
		layoutConfig = new TabLayoutConfig(tabConfig);

		if (layoutConfig.isEnabled()) {
			initializeLayout(context);
		} else {
			initializeStandalonePresentation(context);
		}

		// 12. PlayerInfo must work with or without Layout.
		initializePlayerInfoPresentation(context);

		// 13. Initialize BelowName objective independently of Layout.
		initializeBelowNameObjective(context);

		context.getPlugin().getLogger().info("TAB module initialized successfully.");
	}

	private void initializePresentationGroups(ModuleContext context) {

		context.getPlugin().getLogger().info("Initializing TAB presentation groups...");

		// 1. Load presentation group configuration.
		groupsConfig = new TabGroupsConfig(context);

		// 2. Initialize manual assignments.
		presentationAssignmentManager = new TabPresentationGroupAssignmentManager(groupsConfig);

		// 3. Detect optional LuckPerms integration.
		if (context.getPlugin().getServer().getPluginManager().isPluginEnabled("LuckPerms")) {

			try {

				luckPermsGroupProvider = LuckPermsGroupProviderFactory.create();

				context.getPlugin().getLogger().info("LuckPerms integration initialized successfully.");

			} catch (RuntimeException exception) {

				luckPermsGroupProvider = null;

				context.getPlugin().getLogger().log(java.util.logging.Level.SEVERE,
						"LuckPerms API could not be initialized. "
								+ "Presentation groups will use DEFAULT unless manually assigned.",
						exception);
			}

		} else {

			luckPermsGroupProvider = null;

			context.getPlugin().getLogger().info("LuckPerms not detected. " + "Using DEFAULT presentation group.");
		}

		// 4. Initialize presentation group resolver.
		presentationGroupResolver = new TabPresentationGroupResolver(groupsConfig, presentationAssignmentManager,
				luckPermsGroupProvider);

		context.getPlugin().getLogger()
				.info("TAB presentation groups initialized. " + "Loaded groups: " + groupsConfig.getGroupCount());
	}

	private void initializeStandalonePresentation(ModuleContext context) {

		context.getPlugin().getLogger().info("Initializing standalone TAB presentation...");

		TextFormatter textFormatter = context.getService(TextFormatter.class);

		presentationSynchronizer = new V1_8_R3TabPresentationFactory().createSynchronizer(presentationGroupResolver,
				tabPlaceholderService, textFormatter);

		presentationUpdater = new TabPresentationUpdater(context, presentationSynchronizer);
		presentationListener = new TabPresentationListener(context, presentationUpdater);

		presentationListener.register();

		presentationUpdater.start(PRESENTATION_UPDATE_INTERVAL);
		presentationUpdater.updateAll();

		context.getPlugin().getLogger().info("Standalone TAB presentation initialized successfully.");
	}

	private void initializePlayerInfoPresentation(ModuleContext context) {

		context.getPlugin().getLogger().info("Initializing TAB PlayerInfo presentation...");

		V1_8_R3TabPresentationFactory factory = new V1_8_R3TabPresentationFactory();

		playerInfoSynchronizer = factory.createPlayerInfoSynchronizer(displayNameResolver);
		playerInfoUpdater = new TabPresentationUpdater(context, playerInfoSynchronizer);
		playerInfoListener = new TabPresentationListener(context, playerInfoUpdater);

		playerInfoListener.register();

		playerInfoUpdater.start(PLAYER_INFO_UPDATE_INTERVAL);
		playerInfoUpdater.updateAll();

		context.getPlugin().getLogger().info("TAB PlayerInfo presentation initialized successfully.");
	}

	private void initializeBelowNameObjective(ModuleContext context) {

		context.getPlugin().getLogger().info("Initializing TAB BelowName objective...");

		// 1. Load BelowName configuration.
		belowNameObjectiveConfig = new BelowNameObjectiveConfig(tabConfig);

		if (!belowNameObjectiveConfig.isEnabled()) {

			context.getPlugin().getLogger().info("BelowName objective is disabled.");

			return;
		}

		// 2. Initialize the version-specific packet adapter.
		V1_8_R3BelowNamePacketAdapter packetAdapter = new V1_8_R3BelowNamePacketAdapter();

		// 3. Initialize the objective manager.
		belowNameObjectiveManager = new BelowNameObjectiveManager(belowNameObjectiveConfig, packetAdapter,
				tabPlaceholderService, context.getService(TextFormatter.class), playerManager);

		// 4. Initialize the updater.
		belowNameObjectiveUpdater = new BelowNameObjectiveUpdater(context, belowNameObjectiveManager);

		// 5. Initialize and register the listener.
		belowNameObjectiveListener = new BelowNameObjectiveListener(context, belowNameObjectiveUpdater);

		belowNameObjectiveListener.register();

		// 6. Register the objective for online players.
		belowNameObjectiveManager.initialize();

		// 7. Start periodic updates.
		belowNameObjectiveUpdater.start(BELOWNAME_UPDATE_INTERVAL);

		context.getPlugin().getLogger().info("BelowName objective initialized successfully.");
	}

	private void initializeHeaderFooter(ModuleContext context) {

		headerFooterManager = new HeaderFooterManager(headerFooterConfig);

		TabPlaceholderResolver placeholderResolver = new TabPlaceholderResolver(animationManager);
		TextFormatter textFormatter = context.getService(TextFormatter.class);

		headerFooterFormatter = new HeaderFooterFormatter(placeholderResolver, tabPlaceholderService, textFormatter);
		headerFooterService = new HeaderFooterService(headerFooterManager, headerFooterFormatter, packetAdapter);
		headerFooterUpdater = new HeaderFooterUpdater(context, headerFooterService, playerManager);
		headerFooterListener = new HeaderFooterListener(context, headerFooterUpdater);

		// Register events and start automatic updates.
		headerFooterListener.register();
		headerFooterUpdater.start(HEADER_FOOTER_UPDATE_INTERVAL);

		// Update players already online.
		headerFooterUpdater.updateAll();

		context.getPlugin().getLogger().info("Header and Footer initialized successfully.");
	}

	private void initializeLayout(ModuleContext context) {

		context.getPlugin().getLogger().info("Initializing TAB Layout...");

		// 1. Initialize Layout configuration and manager.
		layoutManager = new TabLayoutManager(layoutConfig);

		// 2. Initialize manual player assignments.
		assignmentManager = new TabPlayerAssignmentManager();

		// 3. Initialize manual group assignments.
		groupAssignmentManager = new TabPlayerGroupAssignmentManager(layoutManager);

		// 4. Initialize group resolution.
		groupResolver = new TabPlayerGroupResolver(layoutManager, groupAssignmentManager, luckPermsGroupProvider);

		// 5. Initialize automatic group assignments.
		groupAutoAssignmentManager = new TabPlayerGroupAutoAssignmentManager(layoutManager, assignmentManager,
				groupResolver);

		// 6. Initialize texture management.
		textureManager = new TabSkinTextureManager();
		textureLoader = new TabSkinTextureLoader(skinsConfig, textureManager);
		textureLoader.load();
		
		// NUEVO ------------
		
		context.getPlugin().getLogger().info(
			    "[gdibCore] Loaded custom textures: "
			    + textureLoader.getLoadedTextureCount()
			);

			context.getPlugin().getLogger().info(
			    "[gdibCore] server_icon registered: "
			    + textureManager.contains("server_icon")
			);
			
		// --------------------

		// 7. Initialize optional MineSkin integration.
		mineSkinConfig = new MineSkinConfig(tabConfig);

		if (mineSkinConfig.isEnabled()) {

			mineSkinApiClient = new MineSkinApiClient();
			mineSkinResponseParser = new MineSkinResponseParser();

			mineSkinService = new MineSkinService(mineSkinApiClient, mineSkinResponseParser, textureManager,
					mineSkinConfig);
			mineSkinSkinLoader = new MineSkinSkinLoader(tabConfig, mineSkinConfig, mineSkinService);
			mineSkinSkinLoader.load();

			context.getPlugin().getLogger().info("MineSkin integration initialized.");

		} else {

			context.getPlugin().getLogger().info("MineSkin integration is disabled.");
		}

		// 8. Initialize texture service.
		textureService = new TabSkinTextureService(textureManager, mineSkinService);

		// 9. Initialize Layout builder.
		layoutBuilder = new TabLayoutBuilder(layoutManager, groupAutoAssignmentManager, textureService);

		// 10. Initialize version-specific Layout packet adapter with presentation group
		// properties.
		layoutPacketAdapter = new V1_8_R3TabLayoutFactory().createAdapter((viewer, target) -> {

			return resolveLayoutTeamProperties(context, target);
		});

		// 11. Initialize Layout updater.
		layoutUpdater = new TabLayoutUpdater(context, layoutBuilder, layoutPacketAdapter, playerManager);

		// 12. Initialize Layout listener.
		layoutListener = new TabLayoutListener(context, layoutUpdater);

		// 13. Register events and start automatic updates.
		layoutListener.register();
		layoutUpdater.start(LAYOUT_UPDATE_INTERVAL);

		// 14. Update players already online.
		layoutUpdater.updateAll();

		context.getPlugin().getLogger().info("TAB Layout initialized successfully.");
	}

	/**
	 * Resolves and validates the presentation properties used by Layout.
	 */
	private V1_8_R3TabTeamProperties resolveLayoutTeamProperties(ModuleContext context, Player target) {

		Objects.requireNonNull(context, "ModuleContext cannot be null");
		Objects.requireNonNull(target, "Target player cannot be null");

		TabPresentationProperties properties = presentationGroupResolver.resolveProperties(target);

		Objects.requireNonNull(properties, "PresentationGroupResolver cannot return null properties");

		String prefix = normalizeTeamProperty(properties.getTagPrefix());
		String suffix = normalizeTeamProperty(properties.getTagSuffix());

		// Resolve internal placeholders and PlaceholderAPI.
		prefix = tabPlaceholderService.parse(target, prefix);
		suffix = tabPlaceholderService.parse(target, suffix);

		// Translate Minecraft color and format codes.
		TextFormatter textFormatter = context.getService(TextFormatter.class);

		prefix = textFormatter.colorize(prefix);
		suffix = textFormatter.colorize(suffix);

		// Validate Minecraft 1.8 team property limits.
		prefix = validateLayoutTeamProperty(context, target, "prefix", prefix);
		suffix = validateLayoutTeamProperty(context, target, "suffix", suffix);

		return new V1_8_R3TabTeamProperties(prefix, suffix);
	}

	/**
	 * Converts null properties into empty strings.
	 */
	private String normalizeTeamProperty(String value) {
		return value == null ? "" : value;
	}

	/**
	 * Validates a Layout team property against the 16-character limit. Invalid
	 * values are replaced with an empty string, never truncated.
	 */
	private String validateLayoutTeamProperty(ModuleContext context, Player target, String property, String value) {

		String warningKey = target.getUniqueId() + ":" + property;

		if (value.length() <= 16) {
			warnedInvalidLayoutProperties.remove(warningKey);
			return value;
		}

		if (warnedInvalidLayoutProperties.add(warningKey)) {

			context.getPlugin().getLogger()
					.warning("[gdibCore] TAB Layout: The " + property + " for player " + target.getName()
							+ " exceeds the Minecraft 1.8 limit of 16 characters. "
							+ "The property will be displayed empty. " + "Current length: " + value.length());
		}

		return "";
	}

	@Override
	public void onDisable(ModuleContext context) {

		// 0. Stop BelowName objective.

		if (belowNameObjectiveListener != null) {
			belowNameObjectiveListener.unregister();
			belowNameObjectiveListener = null;
		}

		if (belowNameObjectiveUpdater != null) {
			belowNameObjectiveUpdater.shutdown();
			belowNameObjectiveUpdater = null;
		}

		belowNameObjectiveManager = null;
		belowNameObjectiveConfig = null;

		// 1. Stop standalone presentation listener.
		if (presentationListener != null) {
			presentationListener.unregister();
			presentationListener = null;
		}

		// 2. Stop standalone presentation updater and clear its teams.
		if (presentationUpdater != null) {

			presentationUpdater.stop();

			if (playerManager != null) {
				for (Player player : playerManager.getOnlinePlayers()) {
					if (player != null && player.isOnline()) {
						presentationUpdater.clearPlayer(player);
					}
				}
			}

			presentationUpdater = null;
		}

		presentationSynchronizer = null;

		// 3. Stop PlayerInfo presentation listener.
		if (playerInfoListener != null) {
			playerInfoListener.unregister();
			playerInfoListener = null;
		}

		// 4. Stop PlayerInfo updater and restore original display names.
		if (playerInfoUpdater != null) {

			playerInfoUpdater.stop();

			if (playerManager != null) {
				for (Player player : playerManager.getOnlinePlayers()) {
					if (player != null && player.isOnline()) {
						playerInfoUpdater.clearPlayer(player);
					}
				}
			}

			playerInfoUpdater = null;
		}

		playerInfoSynchronizer = null;

		// 5. Stop Layout listener.
		if (layoutListener != null) {
			layoutListener.unregister();
			layoutListener = null;
		}

		// 6. Stop Layout updater.
		if (layoutUpdater != null) {

			layoutUpdater.stop();

			// Clear fake entries and teams for online players.
			if (playerManager != null) {
				for (Player player : playerManager.getOnlinePlayers()) {
					if (player != null && player.isOnline()) {
						layoutUpdater.clearPlayer(player);
					}
				}
			}

			layoutUpdater = null;
		}

		// 7. Release Layout packet adapter.
		layoutPacketAdapter = null;
		layoutBuilder = null;

		// 8. Stop MineSkin skin loader.
		if (mineSkinSkinLoader != null) {
			mineSkinSkinLoader.unload();
			mineSkinSkinLoader = null;
		}

		// 9. Shutdown MineSkin service.
		if (mineSkinService != null) {
			mineSkinService.shutdown();
			mineSkinService = null;
		}

		mineSkinApiClient = null;
		mineSkinResponseParser = null;
		mineSkinConfig = null;

		// 10. Unload configured textures.
		if (textureLoader != null) {
			textureLoader.unload();
			textureLoader = null;
		}

		if (textureManager != null) {
			textureManager.clear();
			textureManager = null;
		}

		textureService = null;

		// 11. Release Layout assignment components.
		groupAutoAssignmentManager = null;
		groupResolver = null;
		groupAssignmentManager = null;
		assignmentManager = null;
		layoutManager = null;
		layoutConfig = null;

		// 12. Stop Header and Footer listener.
		if (headerFooterListener != null) {
			headerFooterListener.unregister();
			headerFooterListener = null;
		}

		// 13. Stop Header and Footer updater.
		if (headerFooterUpdater != null) {
			headerFooterUpdater.stop();
			headerFooterUpdater = null;
		}

		// 14. Stop animations.
		if (animationManager != null) {
			animationManager.stopAll();
			animationManager = null;
		}

		// 15. Unregister TAB internal placeholders.
		if (placeholderRegistrar != null) {
			placeholderRegistrar.unregister();
			placeholderRegistrar = null;
		}

		// 16. Release presentation groups.
		if (presentationAssignmentManager != null) {
			presentationAssignmentManager.clear();
			presentationAssignmentManager = null;
		}

		presentationGroupResolver = null;
		luckPermsGroupProvider = null;
		displayNameResolver = null;

		if (groupsConfig != null) {
			groupsConfig.unload();
			groupsConfig = null;
		}

		// 17. Release Header and Footer references.
		headerFooterService = null;
		headerFooterFormatter = null;
		headerFooterManager = null;
		headerFooterConfig = null;
		packetAdapter = null;

		// 18. Release shared references.
		tabPlaceholderService = null;
		playerManager = null;
		placeholderManager = null;
		tabConfig = null;
		
		skinsConfig = null;

		context.getPlugin().getLogger().info("TAB module disabled successfully.");

		warnedInvalidLayoutProperties.clear();
	}
}
