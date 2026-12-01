package me.gdib.core.modules.tab.belowname.config;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.modules.tab.config.TabConfig;

public final class BelowNameObjectiveConfig {

	private final TabConfig tabConfig;

	private boolean enabled;
	private String value;

	public BelowNameObjectiveConfig(TabConfig tabConfig) {

		this.tabConfig = Objects.requireNonNull(tabConfig, "TabConfig cannot be null");

		load();
	}

	public void load() {

		FileConfiguration configuration = Objects.requireNonNull(tabConfig.getConfiguration(),
				"TAB configuration cannot be null");

		String path = "belowname-objective";

		enabled = configuration.getBoolean(path + ".enabled", false);

		value = configuration.getString(path + ".value", "&c❤ %health%");

		if (value == null) {
			value = "&c❤ %health%";
		}
	}

	public void reload() {
		tabConfig.reload();
		load();
	}

	public boolean isEnabled() {
		return enabled;
	}

	public String getValue() {
		return value;
	}
}
