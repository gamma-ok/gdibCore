package me.gdib.core.modules.tab.headerfooter;

import java.util.List;
import java.util.Objects;

import me.gdib.core.modules.tab.config.HeaderFooterConfig;

public final class HeaderFooterManager {

	private final HeaderFooterConfig configuration;

	public HeaderFooterManager(HeaderFooterConfig configuration) {
		this.configuration = Objects.requireNonNull(configuration, "Header/Footer configuration cannot be null");
	}

	public boolean isEnabled() {
		return configuration.isEnabled();
	}

	public List<String> getHeader() {
		return configuration.getHeader();
	}

	public List<String> getFooter() {
		return configuration.getFooter();
	}

	public boolean hasContent() {
		return !getHeader().isEmpty() || !getFooter().isEmpty();
	}
}
