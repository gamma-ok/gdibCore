package me.gdib.core.modules.tab.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.Page;
import me.gdib.core.modules.tab.layout.model.TabLayoutEntry;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;

public final class TabLayoutBuilder {

	private static final String REMAINING_PLAYERS_TEXT = "&7And %remaining% more...";

	private final TabLayoutManager layoutManager;
	private final TabPlayerGroupAutoAssignmentManager groupAssignmentManager;
	private final TabPlaceholderService placeholderService;

	public TabLayoutBuilder(TabLayoutManager layoutManager, TabPlayerGroupAutoAssignmentManager groupAssignmentManager,
			TabPlaceholderService placeholderService) {

		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.groupAssignmentManager = Objects.requireNonNull(groupAssignmentManager,
				"TabPlayerGroupAutoAssignmentManager cannot be null");

		this.placeholderService = Objects.requireNonNull(placeholderService, "TabPlaceholderService cannot be null");
	}

	/**
	 * Builds the custom TAB layout for a specific viewer.
	 *
	 * Page placeholders are resolved individually for each viewer.
	 *
	 * @param onlinePlayers online players
	 * @param viewer        player viewing the TAB
	 * @return ordered layout entries
	 */
	public List<TabLayoutEntry> build(Collection<? extends Player> onlinePlayers, Player viewer) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		if (!layoutManager.isEnabled()) {
			return Collections.emptyList();
		}

		int capacity = layoutManager.getSlotCount();

		Map<Integer, TabLayoutEntry> entries = new TreeMap<>();

		// 1. Add the active page's configured text slots.
		Page currentPage = layoutManager.getCurrentPage();

		if (currentPage != null) {

			for (Map.Entry<Integer, String> slot : currentPage.getSlots().entrySet()) {

				int position = slot.getKey();

				if (!isValidPosition(position)) {
					continue;
				}

				String display = slot.getValue();

				if (display == null || display.isBlank()) {
					continue;
				}

				// Resolve placeholders using the current viewer.
				display = placeholderService.parse(viewer, display);

				if (!display.isBlank()) {
					entries.put(position, TabLayoutEntry.text(position, display));
				}
			}
		}

		// 2. Calculate manual and automatic player assignments.
		Map<Integer, UUID> playerAssignments = groupAssignmentManager.calculateAssignments(onlinePlayers);

		// 3. Add assigned players without overriding page slots.
		for (Map.Entry<Integer, UUID> assignment : playerAssignments.entrySet()) {

			int position = assignment.getKey();

			if (!isValidPosition(position) || entries.containsKey(position)) {
				continue;
			}

			entries.put(position, TabLayoutEntry.player(position, assignment.getValue()));
		}

		// 4. Display the remaining players message when possible.
		int remainingPlayers = groupAssignmentManager.getUnassignedPlayerCount(onlinePlayers);

		if (remainingPlayers > 0) {

			int availablePosition = findAvailablePosition(entries, capacity);

			if (availablePosition != -1) {

				String remainingText = REMAINING_PLAYERS_TEXT.replace("%remaining%", String.valueOf(remainingPlayers));

				remainingText = placeholderService.parse(viewer, remainingText);

				if (!remainingText.isBlank()) {
					entries.put(availablePosition, TabLayoutEntry.text(availablePosition, remainingText));
				}
			}
		}

		// 5. Fill every remaining position with a reserved entry.
		for (int position = 1; position <= capacity; position++) {

			entries.putIfAbsent(position, TabLayoutEntry.reserved(position));
		}

		return Collections.unmodifiableList(new ArrayList<>(entries.values()));
	}

	/**
	 * Finds an available player position.
	 *
	 * Positions reserved by any configured page are excluded.
	 */
	private int findAvailablePosition(Map<Integer, TabLayoutEntry> entries, int capacity) {

		for (int position = 1; position <= capacity; position++) {

			if (!layoutManager.isPlayerSlot(position)) {
				continue;
			}

			if (layoutManager.isReservedSlot(position)) {
				continue;
			}

			if (!entries.containsKey(position)) {
				return position;
			}
		}

		return -1;
	}

	private boolean isValidPosition(int position) {
		return position >= 1 && position <= layoutManager.getSlotCount();
	}
}
