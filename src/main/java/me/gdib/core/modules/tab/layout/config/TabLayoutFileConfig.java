package me.gdib.core.modules.tab.layout.config;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;
import java.io.IOException;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.kernel.ModuleContext;

public final class TabLayoutFileConfig {

	private static final String FILE_NAME = "modules/tab/layout.yml";

	private final ModuleContext context;
	private final ConfigManager configManager;
	private final Logger logger;

	private FileConfiguration configuration;

	private boolean enabled;
	private boolean valid;

	private int slotCount;
	private boolean rotationEnabled;
	private int rotationInterval;

	private List<PlayerSection> playerSections;
	private List<Page> pages;

	public TabLayoutFileConfig(ModuleContext context) {
		this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");

		this.configManager = context.getService(ConfigManager.class);
		this.logger = context.getPlugin().getLogger();

		load();
	}

	public void load() {
		enabled = false;
		valid = false;

		playerSections = Collections.emptyList();
		pages = Collections.emptyList();

		try {
			// Ensure the embedded resource is copied on first startup.
			configManager.loadConfig(FILE_NAME);

			File file = new File(context.getPlugin().getDataFolder(), FILE_NAME);

			// Strict YAML parsing. Bukkit's loadConfiguration()
			// may silently return an empty configuration on invalid YAML.
			YamlConfiguration parsed = new YamlConfiguration();
			parsed.load(file);

			configuration = parsed;

			slotCount = configuration.getInt("slot-count", 80);

			if (slotCount < 1 || slotCount > 80) {
				throw new IllegalArgumentException("slot-count must be between 1 and 80.");
			}

			rotationEnabled = configuration.getBoolean("rotation.enabled", true);

			rotationInterval = configuration.getInt("rotation.interval", 10);

			if (rotationInterval < 1) {
				logger.warning(
						"[gdibCore] TAB Layout: rotation.interval " + "must be at least 1 second. Using 10 seconds.");

				rotationInterval = 10;
			}

			enabled = configuration.getBoolean("enabled", true);

			playerSections = Collections.unmodifiableList(loadPlayerSections());

			pages = Collections.unmodifiableList(loadPages());

			valid = true;

			logger.info("[gdibCore] TAB Layout configuration loaded. " + "Sections: " + playerSections.size()
					+ ", pages: " + pages.size());

		} catch (IOException | InvalidConfigurationException | RuntimeException exception) {

		    enabled = false;
		    valid = false;

		    logger.severe(
		            "[gdibCore] TAB Layout has been disabled because "
		            + "layout.yml could not be loaded: "
		            + exception.getMessage()
		    );
		}
	}

	private List<PlayerSection> loadPlayerSections() {
		List<PlayerSection> result = new ArrayList<>();

		ConfigurationSection root = configuration.getConfigurationSection("player-sections");

		if (root == null) {
			logger.warning("[gdibCore] TAB Layout: player-sections is missing.");

			return result;
		}

		Set<Integer> occupiedSlots = new LinkedHashSet<>();

		for (String name : root.getKeys(false)) {
			String path = "player-sections." + name;

			ConfigurationSection section = configuration.getConfigurationSection(path);

			if (section == null) {
				warn("Invalid player section: " + name);
				continue;
			}

			String permission = section.getString("permission", null);

			if (permission != null) {
				permission = permission.trim();

				if (permission.isEmpty()) {
					permission = null;
				}
			}

			List<String> configuredSlots = section.getStringList("slots");

			if (configuredSlots.isEmpty()) {
				warn("Player section '" + name + "' has no slots.");
				continue;
			}

			List<SlotRange> ranges = new ArrayList<>();
			boolean sectionValid = true;

			for (String configuredRange : configuredSlots) {
				SlotRange range = parseRange(configuredRange, name);

				if (range == null) {
					sectionValid = false;
					continue;
				}

				if (range.getEnd() > slotCount) {
					warn("Player section '" + name + "' contains a range outside slot-count: " + configuredRange);

					sectionValid = false;
					continue;
				}

				boolean overlaps = false;

				for (int slot = range.getStart(); slot <= range.getEnd(); slot++) {

					if (occupiedSlots.contains(slot)) {
						overlaps = true;
						break;
					}
				}

				if (overlaps) {
					warn("Player section '" + name + "' contains an overlapping range: " + configuredRange);

					sectionValid = false;
					continue;
				}

				ranges.add(range);

				for (int slot = range.getStart(); slot <= range.getEnd(); slot++) {
					occupiedSlots.add(slot);
				}
			}

			if (!sectionValid || ranges.isEmpty()) {
				continue;
			}

			result.add(new PlayerSection(name, permission, ranges));
		}

		return result;
	}

	private SlotRange parseRange(String value, String sectionName) {
		if (value == null || value.trim().isEmpty()) {
			warn("Empty slot range in player section '" + sectionName + "'.");

			return null;
		}

		String normalized = value.trim();

		try {
			int separator = normalized.indexOf('-');

			int start;
			int end;

			if (separator < 0) {
				start = Integer.parseInt(normalized);
				end = start;
			} else {
				if (separator != normalized.lastIndexOf('-')) {
					throw new NumberFormatException();
				}

				start = Integer.parseInt(normalized.substring(0, separator).trim());

				end = Integer.parseInt(normalized.substring(separator + 1).trim());
			}

			if (start < 1 || end < start || end > 80) {
				throw new NumberFormatException();
			}

			return new SlotRange(start, end);

		} catch (NumberFormatException exception) {
			warn("Invalid slot range '" + value + "' in player section '" + sectionName + "'.");

			return null;
		}
	}

	private List<Page> loadPages() {
		List<Page> result = new ArrayList<>();

		ConfigurationSection root = configuration.getConfigurationSection("pages");

		if (root == null) {
			warn("No pages section was configured.");
			return result;
		}

		Set<String> normalizedIds = new LinkedHashSet<>();

		for (String id : root.getKeys(false)) {
			String normalizedId = id.toLowerCase(java.util.Locale.ROOT);

			if (!normalizedIds.add(normalizedId)) {
				warn("Duplicate page identifier: " + id);
				continue;
			}

			ConfigurationSection pageSection = root.getConfigurationSection(id);

			if (pageSection == null) {
				warn("Invalid page configuration: " + id);
				continue;
			}

			ConfigurationSection slotsSection = pageSection.getConfigurationSection("slots");

			if (slotsSection == null) {
				warn("Page '" + id + "' has no slots.");
				continue;
			}

			Map<Integer, String> slots = new LinkedHashMap<>();

			for (String key : slotsSection.getKeys(false)) {
				int position;

				try {
					position = Integer.parseInt(key);
				} catch (NumberFormatException exception) {
					warn("Invalid slot '" + key + "' in page '" + id + "'.");

					continue;
				}

				if (position < 1 || position > slotCount) {
					warn("Page '" + id + "' contains slot " + position + " outside slot-count.");

					continue;
				}

				String text = slotsSection.getString(key);

				if (text == null || text.isBlank()) {
					warn("Empty text in page '" + id + "', slot " + position + ".");

					continue;
				}

				slots.put(position, text);
			}

			if (slots.isEmpty()) {
				warn("Page '" + id + "' has no valid slots.");
				continue;
			}

			result.add(new Page(id, slots));
		}

		return result;
	}

	private void warn(String message) {
		logger.warning("[gdibCore] TAB Layout: " + message);
	}

	public boolean isEnabled() {
		return valid && enabled;
	}

	public boolean isValid() {
		return valid;
	}

	public int getSlotCount() {
		return slotCount;
	}

	public boolean isRotationEnabled() {
		return rotationEnabled;
	}

	public int getRotationInterval() {
		return rotationInterval;
	}

	public List<PlayerSection> getPlayerSections() {
		return playerSections;
	}

	public List<Page> getPages() {
		return pages;
	}

	public static final class PlayerSection {

		private final String name;
		private final String permission;
		private final List<SlotRange> ranges;

		private PlayerSection(String name, String permission, List<SlotRange> ranges) {
			this.name = name;
			this.permission = permission;
			this.ranges = Collections.unmodifiableList(new ArrayList<>(ranges));
		}

		public String getName() {
			return name;
		}

		public String getPermission() {
			return permission;
		}

		public List<SlotRange> getRanges() {
			return ranges;
		}

		public boolean hasPermission() {
			return permission != null;
		}
	}

	public static final class SlotRange {

		private final int start;
		private final int end;

		private SlotRange(int start, int end) {
			this.start = start;
			this.end = end;
		}

		public int getStart() {
			return start;
		}

		public int getEnd() {
			return end;
		}

		public boolean contains(int slot) {
			return slot >= start && slot <= end;
		}
	}

	public static final class Page {

		private final String id;
		private final Map<Integer, String> slots;

		private Page(String id, Map<Integer, String> slots) {
			this.id = id;
			this.slots = Collections.unmodifiableMap(new LinkedHashMap<>(slots));
		}

		public String getId() {
			return id;
		}

		public Map<Integer, String> getSlots() {
			return slots;
		}
	}
}
