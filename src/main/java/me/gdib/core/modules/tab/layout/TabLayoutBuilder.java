package me.gdib.core.modules.tab.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.bukkit.Bukkit;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.model.TabLayoutEntry;
import me.gdib.core.modules.tab.layout.model.TabLayoutSlot;
import me.gdib.core.modules.tab.layout.model.TabSkinTexture;
import me.gdib.core.modules.tab.skin.TabSkinTextureService;

public final class TabLayoutBuilder {

	private static final String REMAINING_PLAYERS_TEXT = "&7And %remaining% more...";

	private final TabLayoutManager layoutManager;
	private final TabPlayerGroupAutoAssignmentManager groupAssignmentManager;
	private final TabSkinTextureService textureService;

	public TabLayoutBuilder(TabLayoutManager layoutManager, TabPlayerGroupAutoAssignmentManager groupAssignmentManager,
			TabSkinTextureService textureService) {

		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.groupAssignmentManager = Objects.requireNonNull(groupAssignmentManager,
				"TabPlayerGroupAutoAssignmentManager cannot be null");

		this.textureService = Objects.requireNonNull(textureService, "TabSkinTextureService cannot be null");
	}

	public List<TabLayoutEntry> build(Collection<? extends Player> onlinePlayers) {

		Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

		if (!layoutManager.isEnabled()) {
			return Collections.emptyList();
		}

		int capacity = layoutManager.getSlotCount();

		// Store entries using their final physical TAB positions.
		Map<Integer, TabLayoutEntry> entries = new TreeMap<>();

		// 1. Add configured fixed slots.
		for (TabLayoutSlot slot : layoutManager.getSlots().values()) {

			int position = slot.getPosition();

			if (!layoutManager.isValidPosition(position)) {
				continue;
			}

			String display = slot.hasDisplay() ? slot.getDisplay() : null;

			if (slot.hasSkin()) {

				// Resolve the configured skin.
				TabSkinTexture texture = textureService.getTexture(slot.getSkin());

				if (texture != null) {

					entries.put(position, TabLayoutEntry.customHead(position, display, texture));

					continue;
				}
			}

			// If the skin does not exist, display the text instead.
			if (display != null) {

				entries.put(position, TabLayoutEntry.text(position, display));
			}
		}

		// 2. Calculate manual and automatic player assignments.
		Map<Integer, UUID> playerAssignments = groupAssignmentManager.calculateAssignments(onlinePlayers);

		// 3. Add assigned players without overriding fixed slots.
		for (Map.Entry<Integer, UUID> assignment : playerAssignments.entrySet()) {

			int position = assignment.getKey();

			if (!layoutManager.isValidPosition(position)) {
				continue;
			}

			if (entries.containsKey(position)) {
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

				if (!remainingText.isBlank()) {

					entries.put(availablePosition, TabLayoutEntry.text(availablePosition, remainingText));
				}
			}
		}

		// 5. Fill every remaining position with a reserved entry.
		for (int position = 1; position <= capacity; position++) {

			entries.putIfAbsent(position, TabLayoutEntry.reserved(position));
		}

		// 6. Return an immutable, position-ordered result.
		return Collections.unmodifiableList(new ArrayList<>(entries.values()));
	}

	private int findAvailablePosition(Map<Integer, TabLayoutEntry> entries, int capacity) {

		for (int position = 1; position <= capacity; position++) {

			if (!entries.containsKey(position)) {
				return position;
			}
		}

		return -1;
	}
}
