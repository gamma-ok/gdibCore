package me.gdib.core.modules.tab.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;
import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.SlotRange;

public final class TabPlayerGroupAutoAssignmentManager {

	private final TabLayoutManager layoutManager;
	private final TabPlayerGroupResolver groupResolver;

	public TabPlayerGroupAutoAssignmentManager(TabLayoutManager layoutManager, TabPlayerGroupResolver groupResolver) {

		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.groupResolver = Objects.requireNonNull(groupResolver, "TabPlayerGroupResolver cannot be null");
	}

	/**
	 * Calculates the TAB positions assigned to online players.
	 *
	 * Players are sorted by LuckPerms weight and assigned to their resolved player
	 * section.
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

		// 2. Collect online players for automatic assignment.
		List<Player> playersToAssign = new ArrayList<>(uniquePlayers.values());
		Map<UUID, Integer> playerWeights = new LinkedHashMap<>();

		for (Player player : playersToAssign) {
			playerWeights.put(player.getUniqueId(), groupResolver.getLuckPermsWeight(player));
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
