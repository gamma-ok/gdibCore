package me.gdib.core.modules.tab;

import java.util.Objects;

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

import me.gdib.core.modules.tab.placeholder.TabPlaceholderRegistrar;

import me.gdib.core.modules.tab.skin.MineSkinApiClient;
import me.gdib.core.modules.tab.skin.MineSkinConfig;
import me.gdib.core.modules.tab.skin.MineSkinResponseParser;
import me.gdib.core.modules.tab.skin.MineSkinService;
import me.gdib.core.modules.tab.skin.MineSkinSkinLoader;
import me.gdib.core.modules.tab.skin.TabSkinTextureService;

public final class TabModule extends AbstractModule {

	// General configuration.
	private TabConfig tabConfig;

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

	// Layout configuration.
	private TabLayoutConfig layoutConfig;
	private TabLayoutManager layoutManager;

	// Player assignments.
	private TabPlayerAssignmentManager assignmentManager;
	private TabPlayerGroupAssignmentManager groupAssignmentManager;
	private TabPlayerGroupResolver groupResolver;
	private TabPlayerGroupAutoAssignmentManager groupAutoAssignmentManager;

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

	public TabModule() {
		super(new ModuleDescriptor("tab", "Custom tab list management system.", java.util.List.of(), true));
	}

	@Override
	public void onEnable(ModuleContext context) throws Exception {

		Objects.requireNonNull(context, "ModuleContext cannot be null");

		context.getPlugin().getLogger().info("Initializing TAB module...");

		// 1. Load general TAB configuration.
		tabConfig = new TabConfig(context);

		// 2. Obtain shared services.
		placeholderManager = context.getService(PlaceholderManager.class);

		playerManager = context.getService(PlayerManager.class);

		// 3. Register TAB internal placeholders.
		placeholderRegistrar = new TabPlaceholderRegistrar(placeholderManager, playerManager);

		placeholderRegistrar.register();

		// 4. Initialize animations.
		animationManager = new TabAnimationManager(context);

		TabAnimationLoader animationLoader = new TabAnimationLoader(context, animationManager);

		animationLoader.load();
		animationManager.startAll();

		// 5. Initialize Header and Footer packet adapter.
		packetAdapter = new V1_8_R3TabPacketAdapter();

		// 6. Initialize Header and Footer if enabled.
		if (tabConfig.isHeaderFooterEnabled()) {

			initializeHeaderFooter(context);
		}

		// 7. Initialize custom Layout if enabled.
		layoutConfig = new TabLayoutConfig(tabConfig);

		if (layoutConfig.isEnabled()) {

			initializeLayout(context);
		}

		context.getPlugin().getLogger().info("TAB module initialized successfully.");
	}

	private void initializeHeaderFooter(ModuleContext context) {

		headerFooterConfig = new HeaderFooterConfig(context);

		headerFooterManager = new HeaderFooterManager(headerFooterConfig);

		TabPlaceholderResolver placeholderResolver = new TabPlaceholderResolver(animationManager);

		TextFormatter textFormatter = context.getService(TextFormatter.class);

		headerFooterFormatter = new HeaderFooterFormatter(placeholderResolver, placeholderManager, textFormatter);

		headerFooterService = new HeaderFooterService(headerFooterManager, headerFooterFormatter, packetAdapter);

		headerFooterUpdater = new HeaderFooterUpdater(context, headerFooterService, playerManager);

		headerFooterListener = new HeaderFooterListener(context, headerFooterUpdater);

		// Register events and start automatic updates.
		headerFooterListener.register();

		headerFooterUpdater.start(tabConfig.getUpdateInterval());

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
		groupResolver = new TabPlayerGroupResolver(layoutManager, groupAssignmentManager);

		// 5. Initialize automatic group assignments.
		groupAutoAssignmentManager = new TabPlayerGroupAutoAssignmentManager(layoutManager, assignmentManager,
				groupResolver);

		// 6. Initialize texture management.
		textureManager = new TabSkinTextureManager();

		textureLoader = new TabSkinTextureLoader(tabConfig, textureManager);

		textureLoader.load();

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

		// 10. Initialize version-specific Layout packet adapter.
		layoutPacketAdapter = new V1_8_R3TabLayoutFactory().createAdapter();

		// 11. Initialize Layout updater.
		layoutUpdater = new TabLayoutUpdater(context, layoutBuilder, layoutPacketAdapter, playerManager);

		// 12. Initialize Layout listener.
		layoutListener = new TabLayoutListener(context, layoutUpdater);

		// 13. Register events and start automatic updates.
		layoutListener.register();

		layoutUpdater.start(tabConfig.getUpdateInterval());

		// 14. Update players already online.
		layoutUpdater.updateAll();

		context.getPlugin().getLogger().info("TAB Layout initialized successfully.");
	}

	@Override
	public void onDisable(ModuleContext context) {

		// 1. Stop Layout listener.
		if (layoutListener != null) {

			layoutListener.unregister();
			layoutListener = null;
		}

		// 2. Stop Layout updater.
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

		// 3. Release Layout packet adapter.
		layoutPacketAdapter = null;
		layoutBuilder = null;

		// 4. Stop MineSkin skin loader.
		if (mineSkinSkinLoader != null) {

			mineSkinSkinLoader.unload();
			mineSkinSkinLoader = null;
		}

		// 5. Shutdown MineSkin service.
		if (mineSkinService != null) {

			mineSkinService.shutdown();
			mineSkinService = null;
		}

		mineSkinApiClient = null;
		mineSkinResponseParser = null;
		mineSkinConfig = null;

		// 6. Unload configured textures.
		if (textureLoader != null) {

			textureLoader.unload();
			textureLoader = null;
		}

		if (textureManager != null) {

			textureManager.clear();
			textureManager = null;
		}

		textureService = null;

		// 7. Release Layout assignment components.
		groupAutoAssignmentManager = null;
		groupResolver = null;
		groupAssignmentManager = null;
		assignmentManager = null;

		layoutManager = null;
		layoutConfig = null;

		// 8. Stop Header and Footer listener.
		if (headerFooterListener != null) {

			headerFooterListener.unregister();
			headerFooterListener = null;
		}

		// 9. Stop Header and Footer updater.
		if (headerFooterUpdater != null) {

			headerFooterUpdater.stop();
			headerFooterUpdater = null;
		}

		// 10. Stop animations.
		if (animationManager != null) {

			animationManager.stopAll();
			animationManager = null;
		}

		// 11. Unregister TAB internal placeholders.
		if (placeholderRegistrar != null) {

			placeholderRegistrar.unregister();
			placeholderRegistrar = null;
		}

		// 12. Release Header and Footer references.
		headerFooterService = null;
		headerFooterFormatter = null;
		headerFooterManager = null;
		headerFooterConfig = null;

		packetAdapter = null;

		playerManager = null;
		placeholderManager = null;
		tabConfig = null;

		context.getPlugin().getLogger().info("TAB module disabled successfully.");
	}
}
