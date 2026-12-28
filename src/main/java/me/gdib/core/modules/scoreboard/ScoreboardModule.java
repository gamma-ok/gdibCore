package me.gdib.core.modules.scoreboard;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.event.EventBus;
import me.gdib.core.common.animation.AnimationManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.modules.scoreboard.placeholder.ScoreboardPlaceholderResolver;
import me.gdib.core.modules.scoreboard.listener.ScoreboardListener;
import me.gdib.core.modules.scoreboard.animation.ScoreboardAnimationManager;
import me.gdib.core.modules.scoreboard.presentation.ScoreboardRenderer;
import me.gdib.core.modules.scoreboard.rotation.ScoreboardRotationManager;
import me.gdib.core.modules.scoreboard.config.ScoreboardBoardConfig;
import me.gdib.core.modules.scoreboard.config.ScoreboardConfig;
import me.gdib.core.modules.scoreboard.cooldown.ScoreboardCooldownProvider;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextManager;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;
import me.gdib.core.modules.cooldowns.CooldownsModule;
import me.gdib.core.modules.cooldowns.service.CooldownService;
import me.gdib.core.modules.cooldowns.event.CooldownStartedEvent;
import me.gdib.core.modules.cooldowns.event.CooldownRenewedEvent;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;

/** Owns Scoreboard configuration and the static sidebar lifecycle. */
public final class ScoreboardModule extends AbstractModule {

	private ScoreboardConfig configuration;
	private final Map<String, ScoreboardBoardConfig> boards = new LinkedHashMap<>();
	private ScoreboardRenderer renderer;
	private ScoreboardBoardConfig initialBoard;
	private ScoreboardBoardConfig activeBoard;
	private ScoreboardRotationManager rotationManager;
	private ScoreboardAnimationManager animationManager;
	private int rotationTaskId = -1;
	private ScoreboardListener listener;
	private ScoreboardContextManager contextManager;
	private ScoreboardContextService contextService;
	private EventBus eventBus;
	private CooldownService cooldownService;
	private int cooldownRefreshTaskId = -1;
	private int dynamicRefreshTaskId = -1;
	private Consumer<CooldownStartedEvent> cooldownStartedListener;
	private Consumer<CooldownRenewedEvent> cooldownRenewedListener;
	private Consumer<CooldownEndedEvent> cooldownEndedListener;

	public ScoreboardModule() {
		super(new ModuleDescriptor("scoreboard", "Custom sidebar scoreboard system.", java.util.List.of(), true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		Objects.requireNonNull(context, "ModuleContext cannot be null");
		moduleContextForTasks = context;
		ConfigManager configs = context.getService(ConfigManager.class);
		context.getPlugin().getLogger().info("Loading Scoreboard configuration...");

		FileConfiguration yaml = context.getModuleConfig().getConfig();
		configuration = ScoreboardConfig.load(yaml);
		boards.clear();

		java.util.List<String> boardIdsToLoad = new java.util.ArrayList<>(configuration.getBoardIds());
		// StaffMode is a contextual board, not part of the global rotation. Load it
		// even for existing installations whose scoreboard config predates this board.
		if (!boardIdsToLoad.contains("staffmode")) {
			boardIdsToLoad.add("staffmode");
		}
		// KoTH is contextual and must never enter the normal rotation.
		if (!boardIdsToLoad.contains("koth")) {
			boardIdsToLoad.add("koth");
		}

		for (String boardId : boardIdsToLoad) {
			String path = "modules/scoreboard/boards/" + boardId + ".yml";
			try {
				FileConfiguration boardYaml = configs.loadConfig(path);
				ScoreboardBoardConfig board = ScoreboardBoardConfig.load(boardId, boardYaml);
				boards.put(boardId, board);
			} catch (RuntimeException exception) {
				context.getPlugin().getLogger()
						.warning("Skipping invalid Scoreboard board '" + boardId + "': " + exception.getMessage());
			}
		}

		if (boards.isEmpty()) {
			throw new IllegalStateException("Scoreboard has no valid board files. Check modules/scoreboard/boards/");
		}

		// Keep only valid boards, preserving the order defined in config.yml.
		java.util.List<String> validBoardIds = new java.util.ArrayList<>();
		for (String configuredId : configuration.getBoardIds()) {
			// StaffMode is loaded as a contextual board above, but must never be
			// selected by the normal global rotation. Otherwise it can remain as
			// the fallback board after the StaffMode context is deactivated.
			if (!"staffmode".equalsIgnoreCase(configuredId) && !"koth".equalsIgnoreCase(configuredId) && boards.containsKey(configuredId)) {
				validBoardIds.add(configuredId);
			}
		}
		if (validBoardIds.isEmpty()) {
			throw new IllegalStateException("Scoreboard has no valid configured boards.");
		}

		rotationManager = new ScoreboardRotationManager(validBoardIds, configuration.isRotationEnabled());
		initialBoard = boards.get(rotationManager.getCurrentBoardId());
		activeBoard = initialBoard;

		ScoreboardPlaceholderResolver placeholderResolver = new ScoreboardPlaceholderResolver(
				context.getService(PlaceholderManager.class), context.getPlugin().getLogger());
		if (placeholderResolver.isPlaceholderApiEnabled()) {
			context.getPlugin().getLogger().info("Scoreboard PlaceholderAPI integration initialized successfully.");
		} else {
			context.getPlugin().getLogger()
					.info("PlaceholderAPI not detected for Scoreboard. Internal placeholders only.");
		}

		ScoreboardCooldownProvider cooldownProvider = null;
		if (context.getModuleManager().isEnabled("cooldowns")) {
			CooldownsModule cooldownsModule = (CooldownsModule) context.getModuleManager().getModule("cooldowns")
					.orElse(null);
			if (cooldownsModule != null && cooldownsModule.getCooldownService() != null
					&& cooldownsModule.getConfiguration() != null) {
				cooldownService = cooldownsModule.getCooldownService();
				cooldownProvider = new ScoreboardCooldownProvider(cooldownService, cooldownsModule.getConfiguration(),
						configuration.getCooldownSectionLines());
				registerCooldownListeners(context);
				context.getPlugin().getLogger().info("Scoreboard Cooldowns presentation integration initialized.");
			}
		} else {
			context.getPlugin().getLogger()
					.info("Cooldowns module is disabled; Scoreboard cooldown section will remain blank.");
		}

		contextManager = new ScoreboardContextManager();
		contextService = new ScoreboardContextService(contextManager, this::show);
		context.registerService(ScoreboardContextService.class, contextService);

		renderer = new ScoreboardRenderer(
				Objects.requireNonNull(context.getPlugin().getServer().getScoreboardManager(),
						"Bukkit ScoreboardManager is unavailable"),
				context.getService(TextFormatter.class), placeholderResolver, cooldownProvider,
				context.getPlugin().getLogger());

		animationManager = new ScoreboardAnimationManager(context.getService(AnimationManager.class), configuration,
				frame -> {
					if (renderer != null) {
						for (Player online : Bukkit.getOnlinePlayers()) {
							renderer.updateTitle(online, frame);
						}
					}
				}, frame -> {
					if (renderer != null) {
						for (Player online : Bukkit.getOnlinePlayers()) {
							renderer.updateFooter(online, frame);
						}
					}
				});

		listener = new ScoreboardListener(this, context);
		context.getPlugin().getServer().getPluginManager().registerEvents(listener, context.getPlugin());

		for (Player player : Bukkit.getOnlinePlayers()) {
			show(player);
		}

		animationManager.start();
		startRotation(context);
		startDynamicRefresh(context);
		ensureCooldownRefresh(context);

		context.getPlugin().getLogger().info("Scoreboard rendering initialized. Initial board: " + initialBoard.getId()
				+ "; rotation=" + (rotationManager.isEnabled() ? "enabled" : "disabled"));
	}

	@Override
	public void onDisable(ModuleContext context) {
		stopRotation(context);
		stopDynamicRefresh(context);
		stopCooldownRefresh(context);
		unregisterCooldownListeners();
		if (animationManager != null) {
			animationManager.stop();
			animationManager = null;
		}
		if (listener != null) {
			HandlerList.unregisterAll(listener);
			listener = null;
		}
		if (renderer != null) {
			renderer.shutdown(Bukkit.getOnlinePlayers());
			renderer = null;
		}
		if (contextService != null) {
			context.unregisterService(ScoreboardContextService.class);
			contextService = null;
		}
		if (contextManager != null) {
			contextManager.clearAll();
			contextManager = null;
		}
		initialBoard = null;
		activeBoard = null;
		rotationManager = null;
		boards.clear();
		configuration = null;
		cooldownService = null;
		moduleContextForTasks = null;
	}

	public void show(Player player) {
		if (renderer == null || configuration == null || initialBoard == null || player == null || !player.isOnline()) {
			return;
		}
		String title = animationManager == null ? initialTitle() : animationManager.getCurrentTitle();
		String footer = animationManager == null ? initialFooter() : animationManager.getCurrentFooter();
		ScoreboardBoardConfig selectedBoard = resolveBoard(player);
		renderer.show(player, configuration, selectedBoard, title, footer);
	}

	private ScoreboardBoardConfig resolveBoard(Player player) {
		if (player != null && contextManager != null) {
			String contextualBoardId = contextManager.getEffectiveBoardId(player.getUniqueId(), boards.keySet());
			if (contextualBoardId != null) {
				ScoreboardBoardConfig contextualBoard = boards.get(contextualBoardId);
				if (contextualBoard != null) {
					return contextualBoard;
				}
			}
		}
		return activeBoard == null ? initialBoard : activeBoard;
	}

	private String initialTitle() {
		return configuration == null || configuration.getTitleFrames().isEmpty() ? "gdibCore"
				: configuration.getTitleFrames().get(0);
	}

	private String initialFooter() {
		return configuration == null || configuration.getFooterFrames().isEmpty() ? ""
				: configuration.getFooterFrames().get(0);
	}

	/** Subscribes to timer lifecycle events so the sidebar reacts immediately. */
	private void registerCooldownListeners(ModuleContext context) {
		eventBus = context.getService(EventBus.class);
		cooldownStartedListener = event -> {
			refreshCooldownOwner(event.getInstance().getPlayerId());
			ensureCooldownRefresh(context);
		};
		cooldownRenewedListener = event -> {
			refreshCooldownOwner(event.getCurrent().getPlayerId());
			ensureCooldownRefresh(context);
		};
		cooldownEndedListener = event -> {
			refreshCooldownOwner(event.getInstance().getPlayerId());
			if (cooldownService == null || cooldownService.getActiveCount() == 0) {
				stopCooldownRefresh(context);
			}
		};
		eventBus.subscribe(CooldownStartedEvent.class, cooldownStartedListener);
		eventBus.subscribe(CooldownRenewedEvent.class, cooldownRenewedListener);
		eventBus.subscribe(CooldownEndedEvent.class, cooldownEndedListener);
	}

	private void unregisterCooldownListeners() {
		if (eventBus != null) {
			if (cooldownStartedListener != null)
				eventBus.unsubscribe(CooldownStartedEvent.class, cooldownStartedListener);
			if (cooldownRenewedListener != null)
				eventBus.unsubscribe(CooldownRenewedEvent.class, cooldownRenewedListener);
			if (cooldownEndedListener != null)
				eventBus.unsubscribe(CooldownEndedEvent.class, cooldownEndedListener);
		}
		cooldownStartedListener = null;
		cooldownRenewedListener = null;
		cooldownEndedListener = null;
		eventBus = null;
	}

	private void refreshCooldownOwner(java.util.UUID playerId) {
		if (playerId == null || renderer == null)
			return;
		Player player = Bukkit.getPlayer(playerId);
		if (player != null && player.isOnline())
			show(player);
	}

	/** One shared quarter-second task refreshes only players with active timers. */
	private void ensureCooldownRefresh(ModuleContext context) {
		if (cooldownRefreshTaskId >= 0 || cooldownService == null || cooldownService.getActiveCount() == 0)
			return;
		// Refresh every four ticks (0.2s). The renderer diffs resolved lines in-place,
		// so this task never replaces the player's active scoreboard.
		cooldownRefreshTaskId = context.runTimer(this::refreshActiveCooldowns, 1L, 4L);
	}

	private void refreshActiveCooldowns() {
		if (cooldownService == null || renderer == null)
			return;
		for (Player player : Bukkit.getOnlinePlayers()) {
			if (!cooldownService.getActive(player.getUniqueId()).isEmpty()) {
				show(player);
			}
		}
		if (cooldownService.getActiveCount() == 0 && moduleContextForTasks != null) {
			stopCooldownRefresh(moduleContextForTasks);
		}
	}

	private ModuleContext moduleContextForTasks;

	private void stopCooldownRefresh(ModuleContext context) {
		if (cooldownRefreshTaskId >= 0) {
			context.cancelTask(cooldownRefreshTaskId);
			cooldownRefreshTaskId = -1;
		}
	}

	/**
	 * Refreshes dynamic placeholders once per second without rebuilding the Bukkit
	 * scoreboard. ScoreboardRenderer.show() diffs the resolved lines and only
	 * applies entries whose content actually changed. Players already covered by
	 * the faster cooldown refresh are skipped to avoid duplicate work.
	 */
	private void startDynamicRefresh(ModuleContext context) {
		if (dynamicRefreshTaskId >= 0) {
			return;
		}
		dynamicRefreshTaskId = context.runTimer(this::refreshDynamicPlaceholders, 1L, 10L);
	}

	private void refreshDynamicPlaceholders() {
		if (renderer == null || configuration == null) {
			return;
		}
		for (Player player : Bukkit.getOnlinePlayers()) {
			if (cooldownService != null && !cooldownService.getActive(player.getUniqueId()).isEmpty()) {
				continue;
			}
			show(player);
		}
	}

	private void stopDynamicRefresh(ModuleContext context) {
		if (dynamicRefreshTaskId >= 0) {
			context.cancelTask(dynamicRefreshTaskId);
			dynamicRefreshTaskId = -1;
		}
	}

	private void startRotation(ModuleContext context) {
		if (rotationManager == null || !rotationManager.isEnabled()) {
			return;
		}
		long intervalTicks = Math.max(1L, (long) configuration.getRotationIntervalSeconds() * 20L);
		rotationTaskId = context.runTimer(() -> {
			if (rotationManager == null || renderer == null) {
				return;
			}
			String nextBoardId = rotationManager.advance();
			activeBoard = boards.get(nextBoardId);
			if (activeBoard == null) {
				context.getPlugin().getLogger()
						.warning("Scoreboard rotation selected an unavailable board: " + nextBoardId);
				return;
			}
			for (Player online : Bukkit.getOnlinePlayers()) {
				show(online);
			}
		}, intervalTicks, intervalTicks);
	}

	private void stopRotation(ModuleContext context) {
		if (rotationTaskId >= 0) {
			context.cancelTask(rotationTaskId);
			rotationTaskId = -1;
		}
	}

	/**
	 * Releases all per-player Scoreboard state when a player leaves. Cooldown
	 * timers intentionally remain in CooldownService while the player is offline;
	 * only presentation/context state is discarded here.
	 */
	public void remove(Player player) {
		if (player == null) {
			return;
		}
		if (contextManager != null) {
			contextManager.clear(player.getUniqueId());
		}
		if (renderer != null) {
			renderer.remove(player);
		}
	}

	public ScoreboardConfig getConfiguration() {
		return configuration;
	}

	public Map<String, ScoreboardBoardConfig> getBoards() {
		return java.util.Collections.unmodifiableMap(boards);
	}

	public ScoreboardBoardConfig getActiveBoard() {
		return activeBoard;
	}

	public ScoreboardRotationManager getRotationManager() {
		return rotationManager;
	}

	public ScoreboardContextManager getContextManager() {
		return contextManager;
	}

	public ScoreboardContextService getContextService() {
		return contextService;
	}
}
