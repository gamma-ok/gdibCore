package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;
import java.util.UUID;

import net.minecraft.server.v1_8_R3.PacketPlayOutScoreboardTeam;
import net.minecraft.server.v1_8_R3.Scoreboard;
import net.minecraft.server.v1_8_R3.ScoreboardTeam;
import net.minecraft.server.v1_8_R3.ScoreboardTeamBase;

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
		return createTeamPacket(viewerId, position, profileName, prefix, suffix, true);
	}

	public PacketPlayOutScoreboardTeam createTeamPacket(UUID viewerId, int position, String profileName, String prefix,
			String suffix, boolean nameTagVisible) {
		V1_8_R3TabTeamValidator.validateProfileName(profileName);
		V1_8_R3TabTeamValidator.validateTeamProperties(prefix, suffix);

		ScoreboardTeam team = createLayoutTeam(viewerId, position, prefix, suffix, nameTagVisible);
		team.getPlayerNameSet().add(profileName);
		return new PacketPlayOutScoreboardTeam(team, 0);
	}

	/**
	 * Mode 2: updates an existing layout team's properties.
	 */
	public PacketPlayOutScoreboardTeam createUpdateTeamPacket(UUID viewerId, int position, String prefix,
			String suffix) {
		return createUpdateTeamPacket(viewerId, position, prefix, suffix, true);
	}

	public PacketPlayOutScoreboardTeam createUpdateTeamPacket(UUID viewerId, int position, String prefix,
			String suffix, boolean nameTagVisible) {
		V1_8_R3TabTeamValidator.validateTeamProperties(prefix, suffix);
		return new PacketPlayOutScoreboardTeam(createLayoutTeam(viewerId, position, prefix, suffix, nameTagVisible), 2);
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
			String profileName, String prefix, String suffix, boolean nameTagVisible) {
		V1_8_R3TabTeamValidator.validateProfileName(profileName);
		V1_8_R3TabTeamValidator.validateTeamProperties(prefix, suffix);

		ScoreboardTeam team = createPresentationTeam(targetPlayerId, luckPermsWeight, prefix, suffix, nameTagVisible);
		team.getPlayerNameSet().add(profileName);
		return new PacketPlayOutScoreboardTeam(team, 0);
	}

	/**
	 * Mode 2: updates an existing presentation team's properties.
	 */
	public PacketPlayOutScoreboardTeam createUpdatePresentationTeamPacket(UUID targetPlayerId, int luckPermsWeight,
			String prefix, String suffix, boolean nameTagVisible) {
		V1_8_R3TabTeamValidator.validateTeamProperties(prefix, suffix);
		return new PacketPlayOutScoreboardTeam(createPresentationTeam(targetPlayerId, luckPermsWeight, prefix, suffix, nameTagVisible), 2);
	}

	/**
	 * Mode 1: removes an entire presentation team.
	 */
	public PacketPlayOutScoreboardTeam createRemovePresentationTeamPacket(UUID targetPlayerId, int luckPermsWeight) {
		return new PacketPlayOutScoreboardTeam(createPresentationTeam(targetPlayerId, luckPermsWeight, "", "", true), 1);
	}

	// =====================================================
	// INTERNAL TEAM CREATION
	// =====================================================

	private ScoreboardTeam createLayoutTeam(UUID viewerId, int position, String prefix, String suffix) {
		return createLayoutTeam(viewerId, position, prefix, suffix, true);
	}

	private ScoreboardTeam createLayoutTeam(UUID viewerId, int position, String prefix, String suffix,
			boolean nameTagVisible) {
		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");
		String teamName = sortKeyFactory.createTeamName(viewerId, position);
		ScoreboardTeam team = createTeam(teamName, prefix, suffix);
		team.setNameTagVisibility(nameTagVisible ? ScoreboardTeamBase.EnumNameTagVisibility.ALWAYS
				: ScoreboardTeamBase.EnumNameTagVisibility.NEVER);
		return team;
	}

	private ScoreboardTeam createPresentationTeam(UUID targetPlayerId, int luckPermsWeight, String prefix,
			String suffix, boolean nameTagVisible) {
		String teamName = sortKeyFactory.createPresentationTeamName(targetPlayerId, luckPermsWeight);
		ScoreboardTeam team = createTeam(teamName, prefix, suffix);
		team.setNameTagVisibility(nameTagVisible ? ScoreboardTeamBase.EnumNameTagVisibility.ALWAYS
				: ScoreboardTeamBase.EnumNameTagVisibility.NEVER);
		return team;
	}

	private ScoreboardTeam createTeam(String teamName, String prefix, String suffix) {
		Scoreboard scoreboard = new Scoreboard();

		ScoreboardTeam team = new ScoreboardTeam(scoreboard, teamName);

		team.setDisplayName(teamName);
		team.setPrefix(prefix);
		team.setSuffix(suffix);

		return team;
	}

}
