package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.Objects;

import com.mojang.authlib.GameProfile;

public final class V1_8_R3TabProfileFactory {

	private static final String PROFILE_PREFIX = "gdib";

	/**
	 * Creates a fake GameProfile for a custom TAB entry.
	 *
	 * @param identifier unique identifier for the entry
	 * @return generated GameProfile
	 */
	public GameProfile createProfile(String identifier) {

		validateIdentifier(identifier);

		UUID uuid = generateUUID(identifier);

		String profileName = generateProfileName(uuid);

		return new GameProfile(uuid, profileName);
	}

	/**
	 * Generates a deterministic UUID from the identifier.
	 */
	private UUID generateUUID(String identifier) {

		String uniqueIdentifier = PROFILE_PREFIX + ":" + identifier;

		return UUID.nameUUIDFromBytes(uniqueIdentifier.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Generates a valid 16-character Minecraft profile name.
	 *
	 * The name is derived from the UUID to avoid losing its distinguishing suffix
	 * when truncating.
	 */
	private String generateProfileName(UUID uuid) {

		String uuidHex = uuid.toString().replace("-", "");

		return "g" + uuidHex.substring(0, 15);
	}

	private void validateIdentifier(String identifier) {

		Objects.requireNonNull(identifier, "Profile identifier cannot be null");

		if (identifier.isBlank()) {
			throw new IllegalArgumentException("Profile identifier cannot be empty.");
		}
	}
}
