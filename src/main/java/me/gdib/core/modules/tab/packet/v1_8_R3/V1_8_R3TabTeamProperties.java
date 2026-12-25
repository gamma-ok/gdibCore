package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;

public final class V1_8_R3TabTeamProperties {

	public static final V1_8_R3TabTeamProperties EMPTY = new V1_8_R3TabTeamProperties("", "", true);

	private final String prefix;
	private final String suffix;
	private final boolean nameTagVisible;

	public V1_8_R3TabTeamProperties(String prefix, String suffix) {
		this(prefix, suffix, true);
	}

	public V1_8_R3TabTeamProperties(String prefix, String suffix, boolean nameTagVisible) {
		this.prefix = Objects.requireNonNull(prefix, "Prefix cannot be null");
		this.suffix = Objects.requireNonNull(suffix, "Suffix cannot be null");
		if (prefix.length() > 16) {
			throw new IllegalArgumentException("Team prefix cannot exceed 16 characters.");
		}
		if (suffix.length() > 16) {
			throw new IllegalArgumentException("Team suffix cannot exceed 16 characters.");
		}
		this.nameTagVisible = nameTagVisible;
	}

	public String getPrefix() { return prefix; }
	public String getSuffix() { return suffix; }
	public boolean isNameTagVisible() { return nameTagVisible; }
}
