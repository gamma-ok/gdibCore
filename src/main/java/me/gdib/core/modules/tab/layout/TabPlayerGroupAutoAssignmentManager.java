package me.gdib.core.modules.tab.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;
import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.SlotRange;
import me.gdib.core.modules.tab.layout.model.TabPlayerAssignment;

public final class TabPlayerGroupAutoAssignmentManager {

	private final TabLayoutManager layoutManager;
	private final TabPlayerAssignmentManager assignmentManager;
	private final TabPlayerGroupResolver groupResolver;

	public TabPlayerGroupAutoAssignmentManager(TabLayoutManager layoutManager,
			TabPlayerAssignmentManager assignmentManager, TabPlayerGroupResolver groupResolver) {

		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.assignmentManager = Objects.requireNonNull(assignmentManager, "TabPlayerAssignmentManager cannot be null");

		this.groupResolver = Objects.requireNonNull(groupResolver, "TabPlayerGroupResolver cannot be null");
	}

	/**
	 * Calculates the TAB positions assigned to online players.
	 *
	 * Manual position assignments are preserved. Remaining players are sorted by
	 * LuckPerms weight and assigned to their resolved player section.
	 *
	 * @param onlinePlayers online players
	 * @return slot-to-player assignments
	 */
	public Map<Integer, UUID> calculateAssignments(Collection<? extends Player> onlinePlayers) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		Map<Integer, UUID> result = new LinkedHashMap<>();

		if (!layoutManager.isEnabled()) {
			return Collections.unmodifiableMap(result);
		}

		// 1. Collect unique online players.
		Map<UUID, Player> uniquePlayers = new LinkedHashMap<>();

		for (Player player : onlinePlayers) {

			if (player == null || !player.isOnline()) {
				continue;
			}

			uniquePlayers.putIfAbsent(player.getUniqueId(), player);
		}

		// 2. Preserve valid manual position assignments.
		Set<UUID> manuallyAssignedPlayers = new LinkedHashSet<>();

		for (TabPlayerAssignment assignment : assignmentManager.getAssignments().values()) {

			UUID playerId = assignment.getPlayerId();
			int slot = assignment.getSlot();

			if (!uniquePlayers.containsKey(playerId)) {
				continue;
			}

			// Manual player positions cannot occupy fixed page slots.
			if (!isValidSlot(slot) || layoutManager.isReservedSlot(slot)) {
				continue;
			}

			// Prevent slot collisions.
			if (result.containsKey(slot)) {
				continue;
			}

			result.put(slot, playerId);
			manuallyAssignedPlayers.add(playerId);
		}

		// 3. Collect players who still need an automatic position.
		List<Player> playersToAssign = new ArrayList<>();

		Map<UUID, Integer> playerWeights = new LinkedHashMap<>();

		for (Player player : uniquePlayers.values()) {

			UUID playerId = player.getUniqueId();

			if (manuallyAssignedPlayers.contains(playerId)) {
				continue;
			}

			playersToAssign.add(player);

			// Calculate each player's LuckPerms weight only once.
			playerWeights.put(playerId, groupResolver.getLuckPermsWeight(player));
		}

		// 4. Sort by LuckPerms weight (highest first).
		// UUID provides a deterministic tie-breaker.
		playersToAssign.sort(Comparator.comparingInt((Player player) -> playerWeights.get(player.getUniqueId()))
				.reversed().thenComparing(player -> player.getUniqueId().toString()));

		// 5. Resolve each player's section and assign available positions.
		for (Player player : playersToAssign) {

			PlayerSection section = groupResolver.resolve(player);

			if (section == null) {
				continue;
			}

			// 6. Search available positions across the section ranges.
			for (SlotRange range : section.getRanges()) {

				boolean assigned = false;

				for (int slot = range.getStart(); slot <= range.getEnd(); slot++) {

					// Ignore positions outside the configured capacity.
					if (!isValidSlot(slot)) {
						continue;
					}

					// Fixed page positions are reserved for custom content.
					if (layoutManager.isReservedSlot(slot)) {
						continue;
					}

					// Preserve manual position reservations.
					if (assignmentManager.isSlotOccupied(slot)) {
						continue;
					}

					// Avoid collisions with previous assignments.
					if (result.containsKey(slot)) {
						continue;
					}

					result.put(slot, player.getUniqueId());

					assigned = true;
					break;
				}

				if (assigned) {
					break;
				}
			}
		}

		return Collections.unmodifiableMap(result);
	}

	/**
	 * Checks whether a slot belongs to the configured TAB capacity.
	 */
	private boolean isValidSlot(int slot) {
		return slot >= 1 && slot <= layoutManager.getSlotCount();
	}

	/**
	 * Returns the number of online players without an assigned position.
	 *
	 * @param onlinePlayers online players
	 * @return number of unassigned players
	 */
	public int getUnassignedPlayerCount(Collection<? extends Player> onlinePlayers) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		int onlineCount = 0;

		for (Player player : onlinePlayers) {

			if (player != null && player.isOnline()) {
				onlineCount++;
			}
		}

		int assignedCount = calculateAssignments(onlinePlayers).size();

		return Math.max(0, onlineCount - assignedCount);
	}
}
