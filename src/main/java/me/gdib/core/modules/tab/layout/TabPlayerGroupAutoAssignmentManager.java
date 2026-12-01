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

import me.gdib.core.modules.tab.layout.model.TabLayoutGroup;
import me.gdib.core.modules.tab.layout.model.TabLayoutSlotRange;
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

	public Map<Integer, UUID> calculateAssignments(Collection<? extends Player> onlinePlayers) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		Map<Integer, UUID> result = new LinkedHashMap<>();

		if (!layoutManager.isEnabled()) {
			return Collections.unmodifiableMap(result);
		}

		Set<Player> uniquePlayers = new LinkedHashSet<>();

		for (Player player : onlinePlayers) {

			if (player != null && player.isOnline()) {
				uniquePlayers.add(player);
			}
		}

		Set<UUID> manuallyAssignedPlayers = new LinkedHashSet<>();

		// 1. Preserve manual position assignments.
		for (TabPlayerAssignment assignment : assignmentManager.getAssignments().values()) {

			UUID playerId = assignment.getPlayerId();

			if (!isOnline(uniquePlayers, playerId)) {
				continue;
			}

			result.put(assignment.getSlot(), playerId);
			manuallyAssignedPlayers.add(playerId);
		}

		// 2. Collect remaining players and their LuckPerms weights.
		List<Player> playersToAssign = new ArrayList<>();

		Map<UUID, Integer> playerWeights = new LinkedHashMap<>();

		for (Player player : uniquePlayers) {

			UUID playerId = player.getUniqueId();

			if (manuallyAssignedPlayers.contains(playerId)) {
				continue;
			}

			playersToAssign.add(player);

			// Calculate each player's weight only once.
			playerWeights.put(playerId, groupResolver.getLuckPermsWeight(player));
		}

		// 3. Sort by LuckPerms weight (highest first).
		// UUID provides a deterministic tie-breaker.
		playersToAssign.sort(Comparator.comparingInt((Player player) -> playerWeights.get(player.getUniqueId()))
				.reversed().thenComparing(player -> player.getUniqueId().toString()));

		// 4. Resolve each player's section and assign available positions.
		for (Player player : playersToAssign) {

			UUID playerId = player.getUniqueId();

			TabLayoutGroup group = groupResolver.resolve(player);

			if (group == null) {
				continue;
			}

			// 5. Search available positions across all group ranges.
			for (TabLayoutSlotRange range : group.getRanges()) {

				boolean assigned = false;

				for (int slot = range.getStartSlot(); slot <= range.getEndSlot(); slot++) {

					// Fixed slots have priority over players.
					if (layoutManager.hasSlot(slot)) {
						continue;
					}

					// Preserve manual slot reservations.
					if (assignmentManager.isSlotOccupied(slot)) {
						continue;
					}

					// Avoid collisions with previous assignments.
					if (result.containsKey(slot)) {
						continue;
					}

					result.put(slot, playerId);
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

	private boolean isOnline(Set<Player> onlinePlayers, UUID playerId) {

		for (Player player : onlinePlayers) {

			if (player.getUniqueId().equals(playerId)) {
				return true;
			}
		}

		return false;
	}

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
