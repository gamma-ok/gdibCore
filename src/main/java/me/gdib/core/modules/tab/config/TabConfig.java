package me.gdib.core.modules.tab.config;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.kernel.ModuleConfig;
import me.gdib.core.kernel.ModuleContext;

public final class TabConfig {

	private final ModuleConfig moduleConfig;

	private FileConfiguration configuration;

	private boolean enabled;

	public TabConfig(ModuleContext context) {
		Objects.requireNonNull(context, "Module context cannot be null");

		this.moduleConfig = context.getModuleConfig();

		load();
	}

	public void load() {
		configuration = Objects.requireNonNull(moduleConfig.getConfig(), "TAB configuration cannot be null");

		enabled = configuration.getBoolean("tab.enabled", true);
	}

	public void reload() {
		moduleConfig.reload();
		load();
	}

	public boolean isEnabled() {
		return enabled;
	}

	public FileConfiguration getConfiguration() {
		return configuration;
	}
}
