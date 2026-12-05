package me.gdib.core.modules.tab.layout;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig;
import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.Page;
import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;

public final class TabLayoutManager {

	private final TabLayoutFileConfig config;

	private List<PlayerSection> playerSections;
	private List<Page> pages;

	private Set<Integer> reservedSlots;

	private int activePageIndex;

	public TabLayoutManager(TabLayoutFileConfig config) {
		this.config = Objects.requireNonNull(config, "TabLayoutFileConfig cannot be null");

		this.activePageIndex = 0;

		refresh();
	}

	/**
	 * Refreshes the layout data from the loaded configuration.
	 */
	public void refresh() {

		playerSections = Collections.unmodifiableList(config.getPlayerSections());

		pages = Collections.unmodifiableList(config.getPages());

		Set<Integer> newReservedSlots = new LinkedHashSet<>();

		// Every page reserves its configured positions.
		for (Page page : pages) {
			for (Integer position : page.getSlots().keySet()) {
				newReservedSlots.add(position);
			}
		}

		reservedSlots = Collections.unmodifiableSet(newReservedSlots);

		// Keep the active page index within the available range.
		if (pages.isEmpty()) {
			activePageIndex = 0;
		} else if (activePageIndex >= pages.size()) {
			activePageIndex = 0;
		}
	}

	public boolean isEnabled() {
		return config.isEnabled();
	}

	// --------------------------------------------------
	// Player sections
	// --------------------------------------------------

	public List<PlayerSection> getPlayerSections() {
		return playerSections;
	}

	// --------------------------------------------------
	// Player slot ranges
	// --------------------------------------------------

	public boolean isPlayerSlot(int position) {

		for (PlayerSection section : playerSections) {
			for (TabLayoutFileConfig.SlotRange range : section.getRanges()) {
				if (range.contains(position)) {
					return true;
				}
			}
		}

		return false;
	}

	// --------------------------------------------------
	// Pages
	// --------------------------------------------------

	public Page getCurrentPage() {

		if (pages.isEmpty()) {
			return null;
		}

		return pages.get(activePageIndex);
	}

	public boolean advancePage() {

		if (pages.size() <= 1) {
			return false;
		}

		activePageIndex++;

		if (activePageIndex >= pages.size()) {
			activePageIndex = 0;
		}

		return true;
	}

	// --------------------------------------------------
	// Reserved positions
	// --------------------------------------------------

	public boolean isReservedSlot(int position) {
		return reservedSlots.contains(position);
	}

	// --------------------------------------------------
	// General layout settings
	// --------------------------------------------------

	public int getSlotCount() {
		return config.getSlotCount();
	}

	public boolean isRotationEnabled() {
		return config.isRotationEnabled() && pages.size() > 1;
	}

	public int getRotationInterval() {
		return config.getRotationInterval();
	}

	public int getRotationIntervalTicks() {
		return getRotationInterval() * 20;
	}
}
