package me.gdib.core.modules.tab.layout.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.modules.tab.config.TabConfig;
import me.gdib.core.modules.tab.layout.model.TabLayoutDirection;
import me.gdib.core.modules.tab.layout.model.TabLayoutGroup;
import me.gdib.core.modules.tab.layout.model.TabLayoutSlot;
import me.gdib.core.modules.tab.layout.model.TabLayoutSlotRange;

public final class TabLayoutConfig {

	private final TabConfig tabConfig;

	private boolean enabled;
	private int slotCount;

	private List<TabLayoutSlot> fixedSlots;
	private List<TabLayoutGroup> groups;

	public TabLayoutConfig(TabConfig tabConfig) {
		this.tabConfig = Objects.requireNonNull(tabConfig, "TabConfig cannot be null");

		load();
	}

	public void load() {
		FileConfiguration config = tabConfig.getConfiguration();

		enabled = config.getBoolean("layout.enabled", false);
		slotCount = config.getInt("layout.slot-count", 80);

		if (slotCount < 1 || slotCount > 80) {
			throw new IllegalArgumentException("TAB layout slot-count must be between 1 and 80.");
		}

		fixedSlots = loadFixedSlots(config);
		groups = loadGroups(config);

		validatePositions();
	}

	private List<TabLayoutSlot> loadFixedSlots(FileConfiguration config) {
		List<TabLayoutSlot> result = new ArrayList<>();

		ConfigurationSection section = config.getConfigurationSection("layout.fixed-slots");

		if (section == null) {
			return Collections.unmodifiableList(result);
		}

		Set<Integer> usedPositions = new HashSet<>();

		for (String key : section.getKeys(false)) {

			int position;

			try {
				position = Integer.parseInt(key);
			} catch (NumberFormatException exception) {
				throw new IllegalArgumentException("Invalid TAB fixed slot: " + key, exception);
			}

			if (position < 1 || position > slotCount) {
				throw new IllegalArgumentException(
						"TAB fixed slot " + position + " is outside the configured capacity (1-" + slotCount + ").");
			}

			if (!usedPositions.add(position)) {
				throw new IllegalArgumentException("Duplicate TAB fixed slot position: " + position);
			}

			String path = "layout.fixed-slots." + key;

			String display = config.getString(path + ".display", "");
			String skin = config.getString(path + ".skin", "");
			boolean center = config.getBoolean(path + ".center", false);

			result.add(new TabLayoutSlot(position, display, skin, center));
		}

		return Collections.unmodifiableList(result);
	}

	private List<TabLayoutGroup> loadGroups(FileConfiguration config) {
		List<TabLayoutGroup> result = new ArrayList<>();

		ConfigurationSection section = config.getConfigurationSection("layout.groups");

		if (section == null) {
			return Collections.unmodifiableList(result);
		}

		Set<String> usedNames = new HashSet<>();

		for (String name : section.getKeys(false)) {

			String normalizedName = name.toLowerCase(java.util.Locale.ROOT);

			if (!usedNames.add(normalizedName)) {
				throw new IllegalArgumentException("Duplicate TAB layout group: " + name);
			}

			String path = "layout.groups." + name;

			int priority = config.getInt(path + ".priority", 0);
			String permission = config.getString(path + ".permission", null);

			List<String> configuredRanges = config.getStringList(path + ".slots");

			if (configuredRanges.isEmpty()) {
				throw new IllegalArgumentException(
						"TAB layout group '" + name + "' must define at least one slot range.");
			}

			List<TabLayoutSlotRange> ranges = new ArrayList<>();

			for (String configuredRange : configuredRanges) {
				ranges.add(parseRange(name, configuredRange));
			}

			result.add(new TabLayoutGroup(name, ranges, priority, permission));
		}

		return Collections.unmodifiableList(result);
	}

	private TabLayoutSlotRange parseRange(String groupName, String configuredRange) {
		if (configuredRange == null || configuredRange.isBlank()) {
			throw new IllegalArgumentException("Empty slot range in TAB group '" + groupName + "'.");
		}

		String[] parts = configuredRange.trim().split("-", -1);

		if (parts.length != 2) {
			throw new IllegalArgumentException("Invalid slot range '" + configuredRange + "' in TAB group '" + groupName
					+ "'. Expected format: 1-20.");
		}

		try {
			int startSlot = Integer.parseInt(parts[0].trim());
			int endSlot = Integer.parseInt(parts[1].trim());

			if (endSlot > slotCount) {
				throw new IllegalArgumentException("Slot range '" + configuredRange + "' in TAB group '" + groupName
						+ "' exceeds the configured capacity of " + slotCount + ".");
			}

			return new TabLayoutSlotRange(startSlot, endSlot);

		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException(
					"Invalid slot range '" + configuredRange + "' in TAB group '" + groupName + "'.", exception);
		}
	}

	private void validatePositions() {
		for (TabLayoutGroup group : groups) {
			for (TabLayoutSlotRange range : group.getRanges()) {

				if (range.getEndSlot() > slotCount) {
					throw new IllegalArgumentException(
							"TAB group '" + group.getName() + "' exceeds the configured slot-count.");
				}
			}
		}
	}

	public boolean isEnabled() {
		return enabled;
	}

	public int getSlotCount() {
		return slotCount;
	}

	public List<TabLayoutSlot> getFixedSlots() {
		return fixedSlots;
	}

	public List<TabLayoutGroup> getGroups() {
		return groups;
	}

	public TabLayoutGroup getGroup(String name) {
		if (name == null) {
			return null;
		}

		for (TabLayoutGroup group : groups) {
			if (group.getName().equalsIgnoreCase(name)) {
				return group;
			}
		}

		return null;
	}

	public TabLayoutSlot getSlot(int position) {
		for (TabLayoutSlot slot : fixedSlots) {
			if (slot.getPosition() == position) {
				return slot;
			}
		}

		return null;
	}

	/*
	 * Temporary compatibility methods. They will no longer be needed after
	 * TabLayoutBuilder is migrated to the new configuration structure.
	 */

	@Deprecated
	public List<TabLayoutSlot> getSlots() {
		return getFixedSlots();
	}

	@Deprecated
	public int getColumns() {
		return 4;
	}

	@Deprecated
	public TabLayoutDirection getDirection() {
		return TabLayoutDirection.COLUMNS;
	}

	@Deprecated
	public String getDefaultSkin() {
		return null;
	}

	@Deprecated
	public String getRemainingPlayersText() {
		return "&7And %remaining% more...";
	}
}
