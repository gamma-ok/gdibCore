package me.gdib.core.modules.tab.config;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.kernel.ModuleContext;

public final class TabSkinsConfig {

	private static final String FILE_NAME = "modules/tab/skins.yml";

	private final ConfigManager configManager;

	private FileConfiguration configuration;

	public TabSkinsConfig(ModuleContext context) {

		Objects.requireNonNull(context, "ModuleContext cannot be null");

		this.configManager = context.getService(ConfigManager.class);

		load();
	}

	public void load() {

		configuration = Objects.requireNonNull(configManager.loadConfig(FILE_NAME),
				"TAB skins configuration cannot be null");

		boolean modified = false;

		// Default skin: server_icon
		if (!configuration.contains("server_icon.value")) {
			configuration.set("server_icon.value", "");
			modified = true;
		}

		if (!configuration.contains("server_icon.signature")) {
			configuration.set("server_icon.signature", "");
			modified = true;
		}

		// Default skin: vip_head
		if (!configuration.contains("vip_head.value")) {
			configuration.set("vip_head.value", "");
			modified = true;
		}

		if (!configuration.contains("vip_head.signature")) {
			configuration.set("vip_head.signature", "");
			modified = true;
		}

		if (modified) {
			save();
		}
	}

	public void reload() {

		configManager.reloadConfig(FILE_NAME);

		configuration = Objects.requireNonNull(configManager.getConfig(FILE_NAME),
				"TAB skins configuration cannot be null");
	}

	public void save() {
		configManager.saveConfig(FILE_NAME);
	}

	public FileConfiguration getConfiguration() {
		return configuration;
	}
}
