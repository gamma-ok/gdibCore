package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;
import java.util.UUID;

import net.minecraft.server.v1_8_R3.PacketPlayOutScoreboardTeam;
import net.minecraft.server.v1_8_R3.Scoreboard;
import net.minecraft.server.v1_8_R3.ScoreboardTeam;

public final class V1_8_R3TabTeamPacketFactory {

	private final V1_8_R3TabSortKeyFactory sortKeyFactory;

	public V1_8_R3TabTeamPacketFactory(V1_8_R3TabSortKeyFactory sortKeyFactory) {
		this.sortKeyFactory = Objects.requireNonNull(sortKeyFactory, "SortKeyFactory cannot be null");
	}

	// =====================================================
	// LAYOUT TEAMS
	// =====================================================

	/**
	 * Mode 0: creates a team containing one TAB entry.
	 */
	public PacketPlayOutScoreboardTeam createTeamPacket(UUID viewerId, int position, String profileName) {
		return createTeamPacket(viewerId, position, profileName, "", "");
	}

	/**
	 * Mode 0: creates a layout team with custom properties.
	 */
	public PacketPlayOutScoreboardTeam createTeamPacket(UUID viewerId, int position, String profileName, String prefix,
			String suffix) {
		validateProfileName(profileName);
		validateTeamProperties(prefix, suffix);

		ScoreboardTeam team = createLayoutTeam(viewerId, position, prefix, suffix);

		team.getPlayerNameSet().add(profileName);

		return new PacketPlayOutScoreboardTeam(team, 0);
	}

	/**
	 * Mode 2: updates an existing layout team's properties.
	 */
	public PacketPlayOutScoreboardTeam createUpdateTeamPacket(UUID viewerId, int position, String prefix,
			String suffix) {
		validateTeamProperties(prefix, suffix);

		return new PacketPlayOutScoreboardTeam(createLayoutTeam(viewerId, position, prefix, suffix), 2);
	}

	/**
	 * Mode 3: adds a profile to a layout team.
	 */
	public PacketPlayOutScoreboardTeam createAddEntryPacket(UUID viewerId, int position, String profileName) {
		validateProfileName(profileName);

		ScoreboardTeam team = createLayoutTeam(viewerId, position, "", "");

		team.getPlayerNameSet().add(profileName);

		return new PacketPlayOutScoreboardTeam(team, 3);
	}

	/**
	 * Mode 4: removes a profile from a layout team.
	 */
	public PacketPlayOutScoreboardTeam createRemoveEntryPacket(UUID viewerId, int position, String profileName) {
		validateProfileName(profileName);

		ScoreboardTeam team = createLayoutTeam(viewerId, position, "", "");

		team.getPlayerNameSet().add(profileName);

		return new PacketPlayOutScoreboardTeam(team, 4);
	}

	/**
	 * Mode 1: removes an entire layout team.
	 */
	public PacketPlayOutScoreboardTeam createRemoveTeamPacket(UUID viewerId, int position) {
		return new PacketPlayOutScoreboardTeam(createLayoutTeam(viewerId, position, "", ""), 1);
	}

	// =====================================================
	// PRESENTATION TEAMS
	// =====================================================

	/**
	 * Mode 0: creates a presentation team containing one player.
	 */
	public PacketPlayOutScoreboardTeam createPresentationTeamPacket(UUID targetPlayerId, int luckPermsWeight,
			String profileName, String prefix, String suffix) {
		validateProfileName(profileName);
		validateTeamProperties(prefix, suffix);

		ScoreboardTeam team = createPresentationTeam(targetPlayerId, luckPermsWeight, prefix, suffix);

		team.getPlayerNameSet().add(profileName);

		return new PacketPlayOutScoreboardTeam(team, 0);
	}

	/**
	 * Mode 2: updates an existing presentation team's properties.
	 */
	public PacketPlayOutScoreboardTeam createUpdatePresentationTeamPacket(UUID targetPlayerId, int luckPermsWeight,
			String prefix, String suffix) {
		validateTeamProperties(prefix, suffix);

		return new PacketPlayOutScoreboardTeam(createPresentationTeam(targetPlayerId, luckPermsWeight, prefix, suffix),
				2);
	}

	/**
	 * Mode 1: removes an entire presentation team.
	 */
	public PacketPlayOutScoreboardTeam createRemovePresentationTeamPacket(UUID targetPlayerId, int luckPermsWeight) {
		return new PacketPlayOutScoreboardTeam(createPresentationTeam(targetPlayerId, luckPermsWeight, "", ""), 1);
	}

	// =====================================================
	// INTERNAL TEAM CREATION
	// =====================================================

	private ScoreboardTeam createLayoutTeam(UUID viewerId, int position, String prefix, String suffix) {
		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		String teamName = sortKeyFactory.createTeamName(viewerId, position);

		return createTeam(teamName, prefix, suffix);
	}

	private ScoreboardTeam createPresentationTeam(UUID targetPlayerId, int luckPermsWeight, String prefix,
			String suffix) {
		String teamName = sortKeyFactory.createPresentationTeamName(targetPlayerId, luckPermsWeight);

		return createTeam(teamName, prefix, suffix);
	}

	private ScoreboardTeam createTeam(String teamName, String prefix, String suffix) {
		Scoreboard scoreboard = new Scoreboard();

		ScoreboardTeam team = new ScoreboardTeam(scoreboard, teamName);

		team.setDisplayName(teamName);
		team.setPrefix(prefix);
		team.setSuffix(suffix);

		return team;
	}

	// =====================================================
	// VALIDATION
	// =====================================================

	private void validateProfileName(String profileName) {
		Objects.requireNonNull(profileName, "Profile name cannot be null");

		if (profileName.isBlank() || profileName.length() > 16) {
			throw new IllegalArgumentException("Profile name must contain between 1 and 16 characters.");
		}
	}

	private void validateTeamProperties(String prefix, String suffix) {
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
