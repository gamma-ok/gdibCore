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

	public boolean isValid() {
		return config.isValid();
	}

	public TabLayoutFileConfig getConfig() {
		return config;
	}

	// --------------------------------------------------
	// Player sections
	// --------------------------------------------------

	public List<PlayerSection> getPlayerSections() {
		return playerSections;
	}

	public PlayerSection getPlayerSection(String name) {

		if (name == null || name.isBlank()) {
			return null;
		}

		for (PlayerSection section : playerSections) {
			if (section.getName().equalsIgnoreCase(name)) {
				return section;
			}
		}

		return null;
	}

	public boolean hasPlayerSection(String name) {
		return getPlayerSection(name) != null;
	}

	public int getPlayerSectionCount() {
		return playerSections.size();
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

	public PlayerSection getPlayerSectionForSlot(int position) {

		for (PlayerSection section : playerSections) {
			for (TabLayoutFileConfig.SlotRange range : section.getRanges()) {
				if (range.contains(position)) {
					return section;
				}
			}
		}

		return null;
	}

	// --------------------------------------------------
	// Pages
	// --------------------------------------------------

	public List<Page> getPages() {
		return pages;
	}

	public Page getCurrentPage() {

		if (pages.isEmpty()) {
			return null;
		}

		return pages.get(activePageIndex);
	}

	public Page getPage(String id) {

		if (id == null || id.isBlank()) {
			return null;
		}

		for (Page page : pages) {
			if (page.getId().equalsIgnoreCase(id)) {
				return page;
			}
		}

		return null;
	}

	public int getPageCount() {
		return pages.size();
	}

	public int getActivePageIndex() {
		return activePageIndex;
	}

	public boolean hasPages() {
		return !pages.isEmpty();
	}

	/**
	 * Advances to the next page.
	 *
	 * The page index is shared by all viewers because it is maintained by this
	 * single manager instance.
	 *
	 * @return true if the active page changed.
	 */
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

	public boolean setActivePage(String id) {

		if (id == null || id.isBlank()) {
			return false;
		}

		for (int index = 0; index < pages.size(); index++) {

			if (pages.get(index).getId().equalsIgnoreCase(id)) {
				activePageIndex = index;
				return true;
			}
		}

		return false;
	}

	// --------------------------------------------------
	// Reserved positions
	// --------------------------------------------------

	public boolean isReservedSlot(int position) {
		return reservedSlots.contains(position);
	}

	public Set<Integer> getReservedSlots() {
		return reservedSlots;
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
