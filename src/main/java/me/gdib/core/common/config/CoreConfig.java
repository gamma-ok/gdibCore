package me.gdib.core.common.config;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

public final class CoreConfig {

	private final ConfigManager configManager;
	private FileConfiguration configuration;

	public CoreConfig(ConfigManager configManager) {

		this.configManager = Objects.requireNonNull(configManager, "ConfigManager cannot be null");

		load();
		migrateConfirmationTimeout();
	}

	private void migrateConfirmationTimeout() {
		final String globalPath = "confirmations.timeout-seconds";
		final String legacyFile = "modules/clans/config.yml";
		final String legacyPath = "confirmations.timeout-seconds";
		FileConfiguration legacy = configManager.loadConfig(legacyFile);

		if (!configManager.containsExplicit("config.yml", globalPath)
				&& configManager.containsExplicit(legacyFile, legacyPath)) {
			int legacyValue = legacy.getInt(legacyPath, 10);
			configuration.set(globalPath, legacyValue > 0 ? legacyValue : 10);
			configManager.saveConfig("config.yml");
		}

		if (legacy.contains("confirmations")) {
			legacy.set("confirmations", null);
			configManager.saveConfig(legacyFile);
		}
	}

	public int getConfirmationTimeoutSeconds() {
		int timeout = configuration.getInt("confirmations.timeout-seconds", 10);
		return timeout > 0 ? timeout : 10;
	}

	public void load() {

		this.configuration = Objects.requireNonNull(configManager.loadConfig("config.yml"),
				"Configuration cannot be null");
	}

	public void reload() {

		configManager.reloadConfig("config.yml");

		this.configuration = Objects.requireNonNull(configManager.getConfig("config.yml"),
				"Configuration cannot be null");
	}

	public void save() {
		configManager.saveConfig("config.yml");
	}

	/**
	 * Checks whether a module is enabled in the global configuration.
	 *
	 * Example: Module "tab" -> modules.tab
	 *
	 * If the option does not exist, the descriptor's default value is used.
	 */
	public boolean isModuleEnabled(String moduleName, boolean defaultValue) {

		Objects.requireNonNull(moduleName, "Module name cannot be null");

		String normalizedName = moduleName.trim().toLowerCase(java.util.Locale.ROOT);

		if (normalizedName.isEmpty()) {
			throw new IllegalArgumentException("Module name cannot be empty");
		}

		String path = "modules." + normalizedName;

		// Migrate the former Stats module toggle without changing its enabled state.
		if ("statistic".equals(normalizedName)
				&& !configManager.containsExplicit("config.yml", path)
				&& configManager.containsExplicit("config.yml", "modules.stats")) {
			boolean legacyEnabled = configuration.getBoolean("modules.stats", defaultValue);
			configuration.set(path, legacyEnabled);
			configuration.set("modules.stats", null);
			configManager.saveConfig("config.yml");
			return legacyEnabled;
		}

        // Preserve the previous module toggle for existing installations.
        if ("spawns".equals(normalizedName) && !configuration.contains(path)
                && configuration.contains("modules.spawn")) {
            return configuration.getBoolean("modules.spawn", defaultValue);
        }

		return configuration.getBoolean(path, defaultValue);
	}

	public FileConfiguration getConfiguration() {
		return configuration;
	}
}
