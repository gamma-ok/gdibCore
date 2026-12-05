package me.gdib.core.modules.tab.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import me.gdib.core.modules.tab.layout.model.TabPlayerAssignment;

public final class TabPlayerAutoAssignmentManager {

	private final TabLayoutManager layoutManager;
	private final TabPlayerAssignmentManager assignmentManager;

	public TabPlayerAutoAssignmentManager(TabLayoutManager layoutManager,
			TabPlayerAssignmentManager assignmentManager) {

		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.assignmentManager = Objects.requireNonNull(assignmentManager, "TabPlayerAssignmentManager cannot be null");
	}

	/**
	 * Calculates manual and automatic player positions.
	 *
	 * This legacy UUID-based manager does not resolve player sections. Automatic
	 * positions are restricted to configured player slots.
	 *
	 * @param onlinePlayers online player UUIDs
	 * @return slot-to-player assignments
	 */
	public Map<Integer, UUID> calculateAssignments(Collection<UUID> onlinePlayers) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		Map<Integer, UUID> result = new LinkedHashMap<>();

		if (!layoutManager.isEnabled()) {
			return Collections.unmodifiableMap(result);
		}

		// 1. Collect unique online player UUIDs.
		Set<UUID> onlinePlayerIds = new LinkedHashSet<>();

		for (UUID playerId : onlinePlayers) {

			if (playerId != null) {
				onlinePlayerIds.add(playerId);
			}
		}

		// 2. Preserve valid manual position assignments.
		for (TabPlayerAssignment assignment : assignmentManager.getAssignments().values()) {

			UUID playerId = assignment.getPlayerId();
			int slot = assignment.getSlot();

			if (!onlinePlayerIds.contains(playerId)) {
				continue;
			}

			if (!isValidPosition(slot) || layoutManager.isReservedSlot(slot)) {
				continue;
			}

			if (result.containsKey(slot)) {
				continue;
			}

			result.put(slot, playerId);
		}

		// 3. Identify players who still need an automatic position.
		List<UUID> unassignedPlayers = new ArrayList<>();

		for (UUID playerId : onlinePlayerIds) {

			if (!result.containsValue(playerId)) {
				unassignedPlayers.add(playerId);
			}
		}

		// 4. Fill available configured player positions.
		int nextPlayerIndex = 0;

		for (int slot = 1; slot <= layoutManager.getSlotCount() && nextPlayerIndex < unassignedPlayers.size(); slot++) {

			// Automatic positions must belong to a player section.
			if (!layoutManager.isPlayerSlot(slot)) {
				continue;
			}

			// Fixed page positions are always reserved.
			if (layoutManager.isReservedSlot(slot)) {
				continue;
			}

			// Preserve manual slot reservations.
			if (assignmentManager.isSlotOccupied(slot)) {
				continue;
			}

			if (result.containsKey(slot)) {
				continue;
			}

			UUID playerId = unassignedPlayers.get(nextPlayerIndex);

			result.put(slot, playerId);
			nextPlayerIndex++;
		}

		return Collections.unmodifiableMap(result);
	}

	/**
	 * Returns the number of online players without an assigned position.
	 */
	public int getUnassignedPlayerCount(Collection<UUID> onlinePlayers) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		Set<UUID> uniquePlayers = new LinkedHashSet<>();

		for (UUID playerId : onlinePlayers) {

			if (playerId != null) {
				uniquePlayers.add(playerId);
			}
		}

		Map<Integer, UUID> assignments = calculateAssignments(uniquePlayers);

		return Math.max(0, uniquePlayers.size() - assignments.size());
	}

	private boolean isValidPosition(int position) {
		return position >= 1 && position <= layoutManager.getSlotCount();
	}
}
