package me.gdib.core.kernel;

import java.util.logging.Level;

import java.util.Objects;
import java.util.Optional;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.common.animation.AnimationManager;
import me.gdib.core.common.command.CommandManager;
import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.event.EventBus;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.player.PlayerManager;
import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.common.storage.StorageConfig;
import me.gdib.core.common.storage.StorageInitializer;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.common.text.PlayerTextFormatService;

public final class CoreContext {

	private final JavaPlugin plugin;

	private final ServiceRegistry serviceRegistry;

	private final ModuleManager moduleManager;

	private volatile boolean shutdown;
	private final Map<String, CompletableFuture<?>> shutdownTasks = new LinkedHashMap<>();

	public CoreContext(JavaPlugin plugin) {

		this.plugin = Objects.requireNonNull(plugin, "Plugin cannot be null");

		this.serviceRegistry = new ServiceRegistry();

		initializeServices();

		// Initialize module manager after shared services.
		this.moduleManager = new ModuleManager(this);
	}

	// =========================================================
	// SERVICE INITIALIZATION
	// =========================================================

	private void initializeServices() {

		// Event system
		EventBus eventBus = new EventBus(plugin);
		registerService(EventBus.class, eventBus);

		// Scheduler system
		SchedulerManager schedulerManager = new SchedulerManager(plugin);
		registerService(SchedulerManager.class, schedulerManager);

		// Animation system
		AnimationManager animationManager = new AnimationManager(schedulerManager);
		registerService(AnimationManager.class, animationManager);

		// Configuration system
		ConfigManager configManager = new ConfigManager(plugin);
		registerService(ConfigManager.class, configManager);

		CoreConfig coreConfig = new CoreConfig(configManager);
		registerService(CoreConfig.class, coreConfig);

		// Storage system
		StorageConfig storageConfig = new StorageConfig(configManager);
		registerService(StorageConfig.class, storageConfig);

		StorageManager storageManager = StorageInitializer.initialize(plugin, storageConfig);

		registerService(StorageManager.class, storageManager);

		// Message system
		MessageManager messageManager = new MessageManager(configManager);
		registerService(MessageManager.class, messageManager);

		// Command system
		CommandManager commandManager = new CommandManager(plugin, messageManager);
		registerService(CommandManager.class, commandManager);

		// Placeholder system
		PlaceholderManager placeholderManager = new PlaceholderManager();
		registerService(PlaceholderManager.class, placeholderManager);

		// Player system
		PlayerManager playerManager = new PlayerManager();
		registerService(PlayerManager.class, playerManager);

		// Text formatting system
		TextFormatter textFormatter = new TextFormatter();
		registerService(TextFormatter.class, textFormatter);

		registerService(PlayerTextFormatService.class, new PlayerTextFormatService());
	}

	// =========================================================
	// CORE ACCESS
	// =========================================================

	public JavaPlugin getPlugin() {
		return plugin;
	}

	public ServiceRegistry getServiceRegistry() {
		return serviceRegistry;
	}

	public ModuleManager getModuleManager() {
		return moduleManager;
	}

	// =========================================================
	// CONFIGURATION MANAGEMENT
	// =========================================================

	public void reloadConfigurations() {

		if (shutdown) {
			throw new IllegalStateException("Cannot reload configurations after shutdown");
		}

		ConfigManager configManager = getService(ConfigManager.class);
		CoreConfig coreConfig = getService(CoreConfig.class);
		StorageConfig storageConfig = getService(StorageConfig.class);

		// Keep the active storage provider and its runtime settings unchanged.
		// Switching SQLite/MySQL or connection details requires a server restart.
		FileConfiguration diskConfig = org.bukkit.configuration.file.YamlConfiguration
				.loadConfiguration(new java.io.File(plugin.getDataFolder(), "config.yml"));
		boolean storageRestartRequired = isStorageConfigurationChanged(diskConfig, storageConfig);

		// Stop modules before replacing their configuration objects so that
		// listeners/tasks cannot continue using a mixture of old and new values.
		moduleManager.disableAll();

		try {
			// Reload every configuration already loaded by the core and modules.
			configManager.reloadAll();

			// Refresh the core's reference to the newly loaded config.yml.
			coreConfig.load();

			// MessageManager owns a cached FileConfiguration reference.
			getService(MessageManager.class).reload();

		} finally {
			// Re-enable according to the freshly loaded modules.* settings.
			moduleManager.enableAll();
		}

		if (storageRestartRequired) {
			plugin.getLogger().warning("Storage configuration changed. The active storage provider keeps its current "
					+ "settings; restart the server to apply storage.type or storage connection changes.");
		}

		plugin.getLogger().info("Configurations reloaded and modules refreshed successfully.");
	}

	private boolean isStorageConfigurationChanged(FileConfiguration config, StorageConfig active) {
		return !active.getType().name().equalsIgnoreCase(config.getString("storage.type", "SQLITE"))
				|| !Objects.equals(active.getSQLiteFile(), config.getString("storage.sqlite.file", "database.db"))
				|| !Objects.equals(active.getMySQLHost(), config.getString("storage.mysql.host", "localhost"))
				|| active.getMySQLPort() != config.getInt("storage.mysql.port", 3306)
				|| !Objects.equals(active.getMySQLDatabase(), config.getString("storage.mysql.database", "gdibcore"))
				|| !Objects.equals(active.getMySQLUsername(), config.getString("storage.mysql.username", "root"))
				|| !Objects.equals(active.getMySQLPassword(), config.getString("storage.mysql.password", ""))
				|| active.isMySQLUseSSL() != config.getBoolean("storage.mysql.useSSL", false);
	}

	// =========================================================
	// SERVICE REGISTRY ACCESS
	// =========================================================

	public <T> void registerService(Class<T> type, T service) {
		serviceRegistry.register(type, service);
	}

	public <T> T getService(Class<T> type) {
		return serviceRegistry.get(type);
	}

	public <T> Optional<T> getOptionalService(Class<T> type) {
		return serviceRegistry.getOptional(type);
	}

	// =========================================================
	// SHUTDOWN
	// =========================================================

	public void shutdown() {

		// Prevent multiple shutdown executions.
		if (shutdown) {
			return;
		}

		shutdown = true;

		plugin.getLogger().info("Starting gdibCore shutdown...");

		// 1. Disable all modules.
		executeShutdownStep("Disabling modules", () -> moduleManager.disableAll());

		// 2. Clear registered commands.
		executeShutdownStep("Clearing registered commands",
				() -> getOptionalService(CommandManager.class).ifPresent(CommandManager::clear));

		// 3. Stop animations.
		executeShutdownStep("Stopping animations",
				() -> getOptionalService(AnimationManager.class).ifPresent(AnimationManager::stopAll));

		// 4. Cancel scheduled tasks.
		executeShutdownStep("Cancelling scheduled tasks",
				() -> getOptionalService(SchedulerManager.class).ifPresent(SchedulerManager::cancelAll));

		// 5. Clear event listeners.
		executeShutdownStep("Clearing event listeners",
				() -> getOptionalService(EventBus.class).ifPresent(EventBus::clear));

		// 6. Wait for every service to finish its final persistence operations.
		executeShutdownStep("Waiting for pending persistence", this::awaitShutdownTasks);

		// 7. Close storage only after the tracked persistence operations have settled.
		executeShutdownStep("Closing storage", this::shutdownStorage);

		// 8. Clear temporary data.
		executeShutdownStep("Clearing placeholders",
				() -> getOptionalService(PlaceholderManager.class).ifPresent(PlaceholderManager::clear));

		// 9. Save configurations.
		executeShutdownStep("Saving configurations",
				() -> getOptionalService(ConfigManager.class).ifPresent(ConfigManager::saveAll));

		// 10. Unload configurations.
		executeShutdownStep("Unloading configurations",
				() -> getOptionalService(ConfigManager.class).ifPresent(ConfigManager::unloadAll));

		// 11. Clear service registry.
		executeShutdownStep("Clearing service registry", () -> serviceRegistry.clear());

		plugin.getLogger().info("gdibCore shutdown process completed.");
	}

	// =========================================================
	// STORAGE SHUTDOWN
	// =========================================================

	private void shutdownStorage() {

		Optional<StorageManager> storage = getOptionalService(StorageManager.class);
		if (!storage.isPresent()) {
			return;
		}

		try {
			storage.get().shutdown().get(30L, TimeUnit.SECONDS);
			plugin.getLogger().info("Storage provider closed successfully.");
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			plugin.getLogger().severe("Interrupted while closing the storage provider.");
		} catch (TimeoutException exception) {
			plugin.getLogger().severe("Timed out while closing the storage provider after 30 seconds.");
		} catch (Exception exception) {
			plugin.getLogger().log(Level.SEVERE, "Failed to close storage provider: " + rootMessage(exception), exception);
		}
	}

	/**
	 * Registers asynchronous persistence that must finish before the storage
	 * provider closes.
	 */
	public synchronized void trackShutdownTask(String name, CompletableFuture<?> future) {
		Objects.requireNonNull(name, "Shutdown task name cannot be null");
		Objects.requireNonNull(future, "Shutdown task future cannot be null");
		shutdownTasks.put(name, future);
	}

	private void awaitShutdownTasks() {
		Map<String, CompletableFuture<?>> tasks;
		synchronized (this) {
			tasks = new LinkedHashMap<>(shutdownTasks);
		}
		if (tasks.isEmpty()) {
			return;
		}

		CompletableFuture<?>[] futures = tasks.values().toArray(new CompletableFuture<?>[0]);
		try {
			CompletableFuture.allOf(futures).get(30L, TimeUnit.SECONDS);
			plugin.getLogger().info("All tracked persistence operations completed (" + tasks.size() + ").");
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			plugin.getLogger().severe("Interrupted while waiting for persistence operations.");
		} catch (TimeoutException exception) {
			plugin.getLogger().severe("Timed out waiting for persistence operations after 30 seconds.");
			for (Map.Entry<String, CompletableFuture<?>> entry : tasks.entrySet()) {
				if (!entry.getValue().isDone()) {
					plugin.getLogger().severe("Persistence operation still pending: " + entry.getKey());
				}
			}
		} catch (Exception exception) {
			plugin.getLogger().severe("One or more persistence operations failed: " + rootMessage(exception));
			for (Map.Entry<String, CompletableFuture<?>> entry : tasks.entrySet()) {
				CompletableFuture<?> future = entry.getValue();
				if (future.isCompletedExceptionally()) {
					try {
						future.join();
					} catch (Exception failure) {
						plugin.getLogger()
								.severe("Persistence failed for " + entry.getKey() + ": " + rootMessage(failure));
					}
				}
			}
		}
	}

	private static String rootMessage(Throwable error) {
		Throwable cause = error;
		while (cause.getCause() != null) {
			cause = cause.getCause();
		}
		return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
	}

	// =========================================================
	// SHUTDOWN STEP EXECUTION
	// =========================================================

	private void executeShutdownStep(String operation, Runnable action) {

		try {

			action.run();

			plugin.getLogger().info(operation + " completed.");

		} catch (Exception exception) {
			plugin.getLogger().log(Level.SEVERE, operation + " failed: " + exception.getMessage(), exception);
		}
	}

}
