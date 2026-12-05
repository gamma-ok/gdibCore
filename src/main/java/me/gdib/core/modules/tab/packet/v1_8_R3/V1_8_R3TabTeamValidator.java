package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;

/**
 * Shared validation for Minecraft 1.8 scoreboard team properties.
 */
final class V1_8_R3TabTeamValidator {

	private V1_8_R3TabTeamValidator() {
	}

	static void validateProfileName(String profileName) {
		Objects.requireNonNull(profileName, "Profile name cannot be null");

		if (profileName.isBlank() || profileName.length() > 16) {
			throw new IllegalArgumentException("Profile name must contain between 1 and 16 characters.");
		}
	}

	static void validateTeamProperties(String prefix, String suffix) {
		Objects.requireNonNull(prefix, "Prefix cannot be null");
		Objects.requireNonNull(suffix, "Suffix cannot be null");

		if (prefix.length() > 16) {
			throw new IllegalArgumentException("Team prefix cannot exceed 16 characters.");
		}

		if (suffix.length() > 16) {
			throw new IllegalArgumentException("Team suffix cannot exceed 16 characters.");
		}
	}
}
