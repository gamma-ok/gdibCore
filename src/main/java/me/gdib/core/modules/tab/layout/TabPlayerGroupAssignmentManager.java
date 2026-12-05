package me.gdib.core.modules.tab.layout;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;
import me.gdib.core.modules.tab.layout.model.TabPlayerGroupAssignment;

public final class TabPlayerGroupAssignmentManager {

	private final TabLayoutManager layoutManager;

	private final Map<UUID, TabPlayerGroupAssignment> assignments;

	public TabPlayerGroupAssignmentManager(TabLayoutManager layoutManager) {

		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.assignments = new LinkedHashMap<>();
	}

	/**
	 * Manually assigns a player to a configured player section.
	 *
	 * @param playerId    player UUID
	 * @param sectionName configured section name
	 * @return true if the assignment was successful
	 */
	public boolean assign(UUID playerId, String sectionName) {

		if (playerId == null || sectionName == null) {
			return false;
		}

		String normalizedName = sectionName.trim();

		if (normalizedName.isEmpty()) {
			return false;
		}

		// Verify that the requested player section exists.
		PlayerSection section = layoutManager.getPlayerSection(normalizedName);

		if (section == null) {
			return false;
		}

		// Store the canonical name defined in the configuration.
		TabPlayerGroupAssignment assignment = new TabPlayerGroupAssignment(playerId, section.getName());

		// Register or replace the player's manual assignment.
		assignments.put(playerId, assignment);

		return true;
	}

	/**
	 * Removes a player's manual section assignment.
	 *
	 * @param playerId player UUID
	 * @return true if an assignment was removed
	 */
	public boolean unassign(UUID playerId) {

		if (playerId == null) {
			return false;
		}

		return assignments.remove(playerId) != null;
	}

	/**
	 * Returns a player's manual section assignment.
	 *
	 * @param playerId player UUID
	 * @return assignment, or null if none exists
	 */
	public TabPlayerGroupAssignment getAssignment(UUID playerId) {

		if (playerId == null) {
			return null;
		}

		return assignments.get(playerId);
	}

	/**
	 * Returns the manually assigned section name.
	 *
	 * @param playerId player UUID
	 * @return section name, or null if none exists
	 */
	public String getAssignedGroup(UUID playerId) {

		TabPlayerGroupAssignment assignment = getAssignment(playerId);

		return assignment == null ? null : assignment.getGroupName();
	}

	/**
	 * Checks whether a player has a manual section assignment.
	 */
	public boolean hasAssignment(UUID playerId) {
		return playerId != null && assignments.containsKey(playerId);
	}

	/**
	 * Returns an immutable snapshot of all manual assignments.
	 */
	public Map<UUID, TabPlayerGroupAssignment> getAssignments() {

		return Collections.unmodifiableMap(new LinkedHashMap<>(assignments));
	}

	public int getAssignmentCount() {
		return assignments.size();
	}

	/**
	 * Removes all manual section assignments.
	 */
	public void clear() {
		assignments.clear();
	}
}
