package me.gdib.core.modules.tab.config;

import java.util.List;
import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.kernel.ModuleConfig;
import me.gdib.core.kernel.ModuleContext;

public final class HeaderFooterConfig {

	private final ModuleConfig moduleConfig;

	private boolean enabled;

	private List<String> header;
	private List<String> footer;

	public HeaderFooterConfig(ModuleContext context) {
		Objects.requireNonNull(context, "Module context cannot be null");

		this.moduleConfig = context.getModuleConfig();

		this.header = List.of();
		this.footer = List.of();

		load();
	}

	public void load() {
		FileConfiguration configuration = Objects.requireNonNull(moduleConfig.getConfig(),
				"TAB configuration cannot be null");

		boolean loadedEnabled = configuration.getBoolean("header-footer.enabled", true);

		List<String> loadedHeader = configuration.getStringList("header-footer.header");

		List<String> loadedFooter = configuration.getStringList("header-footer.footer");

		if (loadedHeader.stream().anyMatch(Objects::isNull)) {
			throw new IllegalArgumentException("Header cannot contain null values.");
		}

		if (loadedFooter.stream().anyMatch(Objects::isNull)) {
			throw new IllegalArgumentException("Footer cannot contain null values.");
		}

		this.enabled = loadedEnabled;
		this.header = List.copyOf(loadedHeader);
		this.footer = List.copyOf(loadedFooter);
	}

	public boolean isEnabled() {
		return enabled;
	}

	public List<String> getHeader() {
		return header;
	}

	public List<String> getFooter() {
		return footer;
	}
}
