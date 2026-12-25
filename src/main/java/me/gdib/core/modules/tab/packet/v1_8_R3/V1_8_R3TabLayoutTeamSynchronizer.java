package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import me.gdib.core.modules.tab.layout.model.TabLayoutEntry;

import net.minecraft.server.v1_8_R3.EntityPlayer;

public final class V1_8_R3TabLayoutTeamSynchronizer {

	private final V1_8_R3TabTeamManager teamManager;

	private final V1_8_R3TabFakeEntryManager fakeEntryManager;

	private final V1_8_R3TabTeamPropertiesProvider propertiesProvider;

	/**
	 * Backwards-compatible constructor.
	 *
	 * Uses empty properties until a provider is configured.
	 */
	public V1_8_R3TabLayoutTeamSynchronizer(V1_8_R3TabTeamManager teamManager,
			V1_8_R3TabFakeEntryManager fakeEntryManager) {
		this(teamManager, fakeEntryManager, (viewer, target) -> V1_8_R3TabTeamProperties.EMPTY);
	}

	public V1_8_R3TabLayoutTeamSynchronizer(V1_8_R3TabTeamManager teamManager,
			V1_8_R3TabFakeEntryManager fakeEntryManager, V1_8_R3TabTeamPropertiesProvider propertiesProvider) {
		this.teamManager = Objects.requireNonNull(teamManager, "TeamManager cannot be null");

		this.fakeEntryManager = Objects.requireNonNull(fakeEntryManager, "FakeEntryManager cannot be null");

		this.propertiesProvider = Objects.requireNonNull(propertiesProvider, "PropertiesProvider cannot be null");
	}

	/**
	 * Synchronizes team membership and properties for real and fake TAB entries.
	 *
	 * Must run after fake entries have been synchronized.
	 */
	public void synchronize(Player viewer, Iterable<TabLayoutEntry> layoutEntries) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		Objects.requireNonNull(layoutEntries, "Layout entries cannot be null");

		if (!viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		Map<Integer, DesiredTeam> desiredTeams = new TreeMap<>();

		// 1. Build the desired team assignments.
		for (TabLayoutEntry entry : layoutEntries) {

			Objects.requireNonNull(entry, "Layout cannot contain null entries");

			String profileName = resolveProfileName(viewer, entry);

			if (profileName == null) {
				continue;
			}

			V1_8_R3TabTeamProperties properties = resolveProperties(viewer, entry);

			DesiredTeam previous = desiredTeams.put(entry.getPosition(), new DesiredTeam(profileName, properties));

			if (previous != null) {
				throw new IllegalArgumentException("Duplicate layout position: " + entry.getPosition());
			}
		}

		// 2. Retrieve current team assignments.
		Map<Integer, String> currentTeams = teamManager.getRegisteredTeams(viewerId);

		// 3. Remove obsolete or replaced teams.
		for (Map.Entry<Integer, String> current : currentTeams.entrySet()) {

			int position = current.getKey();

			DesiredTeam desired = desiredTeams.get(position);

			if (desired == null || !desired.profileName.equals(current.getValue())) {

				teamManager.unregister(viewer, position);
			}
		}

		// 4. Synchronize missing and existing teams.
		Map<Integer, String> updatedTeams = teamManager.getRegisteredTeams(viewerId);

		for (Map.Entry<Integer, DesiredTeam> desired : desiredTeams.entrySet()) {

			int position = desired.getKey();

			DesiredTeam desiredTeam = desired.getValue();

			String currentProfile = updatedTeams.get(position);

			// Register missing teams.
			if (currentProfile == null) {

				teamManager.register(viewer, position, desiredTeam.profileName, desiredTeam.properties.getPrefix(),
						desiredTeam.properties.getSuffix(), desiredTeam.properties.isNameTagVisible());

				continue;
			}

			// Update existing team properties.
			teamManager.updateProperties(viewer, position, desiredTeam.properties.getPrefix(),
					desiredTeam.properties.getSuffix(), desiredTeam.properties.isNameTagVisible());
		}
	}

	/**
	 * Resolves properties for a layout entry.
	 *
	 * Fake entries never receive player tag properties.
	 */
	private V1_8_R3TabTeamProperties resolveProperties(Player viewer, TabLayoutEntry entry) {
		if (!entry.isPlayer()) {
			return V1_8_R3TabTeamProperties.EMPTY;
		}

		Player target = Bukkit.getPlayer(entry.getPlayerId());

		if (target == null || !target.isOnline()) {
			return V1_8_R3TabTeamProperties.EMPTY;
		}

		V1_8_R3TabTeamProperties properties = propertiesProvider.resolve(viewer, target);

		Objects.requireNonNull(properties, "PropertiesProvider cannot return null");
		boolean nameTagVisible = !target.hasPotionEffect(PotionEffectType.INVISIBILITY);
		return new V1_8_R3TabTeamProperties(properties.getPrefix(), properties.getSuffix(), nameTagVisible);
	}

	/**
	 * Resolves the profile name associated with an entry.
	 */
	private String resolveProfileName(Player viewer, TabLayoutEntry entry) {
		if (entry.isPlayer()) {

			Player target = Bukkit.getPlayer(entry.getPlayerId());

			if (target == null || !target.isOnline()) {
				return null;
			}

			return target.getName();
		}

		EntityPlayer fakePlayer = fakeEntryManager.get(viewer.getUniqueId(), entry.getPosition());

		return fakePlayer == null ? null : fakePlayer.getName();
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("TAB team synchronization must run " + "on the main server thread.");
		}
	}

	private static final class DesiredTeam {

		private final String profileName;

		private final V1_8_R3TabTeamProperties properties;

		private DesiredTeam(String profileName, V1_8_R3TabTeamProperties properties) {
			this.profileName = profileName;
			this.properties = properties;
		}
	}
}
