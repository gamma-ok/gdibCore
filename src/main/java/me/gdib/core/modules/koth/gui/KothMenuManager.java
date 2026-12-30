package me.gdib.core.modules.koth.gui;

import java.util.*;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.koth.model.KothDefinition;
import me.gdib.core.modules.koth.service.KothManager;
import me.gdib.core.modules.koth.service.KothRewardMenuManager;
import me.gdib.core.modules.koth.service.KothScheduleManager;

/** Configurable KoTH administration inventories. */
public final class KothMenuManager implements Listener {
	public static final String MENU_FILE = "modules/koth/menus.yml";
	private final ModuleContext context;
	private final KothManager koths;
	private final KothScheduleManager schedules;
	private final KothRewardMenuManager rewardMenus;
	private final MessageManager messages;
	private final ConfigManager configs;
	private final Map<UUID, MenuHolder> active = new HashMap<>();
	private final Map<UUID, Deque<MenuState>> history = new HashMap<>();
	private final Map<UUID, PendingInput> inputs = new java.util.concurrent.ConcurrentHashMap<>();
	private final Set<UUID> closingForInput = new HashSet<>();
	private final Set<UUID> transitioning = new HashSet<>();

	private enum Type {
		MANAGE, SETTINGS, COMMANDS, SCHEDULES
	}

	private enum Input {
		RENAME, CAPTURE, MAXIMUM, POINTS, COMMAND, SCHEDULE
	}

	private static final class MenuState {
		final Type type;
		final int kothId;
		final int page;

		MenuState(Type type, int kothId, int page) {
			this.type = type;
			this.kothId = kothId;
			this.page = page;
		}
	}

	private static final class MenuHolder implements InventoryHolder {
		final UUID owner;
		final MenuState state;
		private Inventory inventory;

		MenuHolder(UUID owner, MenuState state) {
			this.owner = owner;
			this.state = state;
		}

		void setInventory(Inventory inventory) {
			this.inventory = inventory;
		}

		@Override
		public Inventory getInventory() {
			return inventory;
		}
	}

	private static final class PendingInput {
		final Input type;
		final int kothId;
		final String entryId;
		final int page;
		final long expiresAt;
		int taskId;

		PendingInput(Input type, int kothId, String entryId, int page, long expiresAt) {
			this.type = type;
			this.kothId = kothId;
			this.entryId = entryId;
			this.page = page;
			this.expiresAt = expiresAt;
		}
	}

	public KothMenuManager(ModuleContext context, KothManager koths, KothScheduleManager schedules,
			KothRewardMenuManager rewardMenus, MessageManager messages) {
		this.context = context;
		this.koths = koths;
		this.schedules = schedules;
		this.rewardMenus = rewardMenus;
		this.messages = messages;
		this.configs = context.getService(ConfigManager.class);
		configs.loadConfig(MENU_FILE);
		validateConfiguration();
	}

	public void openManage(Player player) {
		history.remove(player.getUniqueId());
		open(player, new MenuState(Type.MANAGE, -1, 0), false);
	}

	public void openSettings(Player player, KothDefinition koth) {
		if (koth == null)
			return;
		history.remove(player.getUniqueId());
		open(player, new MenuState(Type.SETTINGS, koth.getId(), 0), false);
	}

	private FileConfiguration cfg() {
		return configs.getConfig(MENU_FILE);
	}

	private String path(Type type) {
		switch (type) {
		case MANAGE:
			return "gui.manage";
		case SETTINGS:
			return "gui.settings";
		case COMMANDS:
			return "gui.reward-commands";
		default:
			return "gui.schedule-list";
		}
	}

	private void open(Player player, MenuState state, boolean remember) {
		if (player == null || !player.isOnline())
			return;
		if (remember) {
			MenuHolder current = active.get(player.getUniqueId());
			if (current != null)
				history.computeIfAbsent(player.getUniqueId(), id -> new ArrayDeque<>()).push(current.state);
		}
		String base = path(state.type);
		int rows = clamp(cfg().getInt(base + ".rows", state.type == Type.SETTINGS ? 3 : 6), 1, 6);
		KothDefinition koth = state.kothId < 0 ? null : koths.get(state.kothId);
		int capacity = contentSlots(rows * 9, base + ".items", state.type != Type.SETTINGS).size();
		int total = state.type == Type.MANAGE ? koths.getDefinitions().size()
				: state.type == Type.COMMANDS && koth != null ? commandCount(koth)
						: state.type == Type.SCHEDULES && koth != null ? schedulesFor(koth).size() : 0;
		int maxPage = pages(total, capacity);
		int currentPage = clamp(state.page, 0, maxPage - 1);
		state = new MenuState(state.type, state.kothId, currentPage);
		String title = expand(cfg().getString(base + ".title", "&8KoTH Manage"), player, koth, null, null, null);
		title = title.replace("<page>", String.valueOf(currentPage + 1)).replace("<max>", String.valueOf(maxPage));
		MenuHolder holder = new MenuHolder(player.getUniqueId(), state);
		Inventory inventory = Bukkit.createInventory(holder, rows * 9, color(title));
		holder.setInventory(inventory);
		switch (state.type) {
		case MANAGE:
			renderManage(player, inventory, state);
			break;
		case SETTINGS:
			renderSettings(player, inventory, koth);
			break;
		case COMMANDS:
			renderCommands(player, inventory, state, koth);
			break;
		case SCHEDULES:
			renderSchedules(player, inventory, state, koth);
			break;
		}
		fill(inventory);
		active.put(player.getUniqueId(), holder);
		player.openInventory(inventory);
	}

	private void renderManage(Player player, Inventory inventory, MenuState state) {
		List<KothDefinition> list = new ArrayList<>(koths.getDefinitions());
		list.sort(Comparator.comparingInt(KothDefinition::getId));
		List<Integer> slots = contentSlots(inventory.getSize(), "gui.manage.items", true);
		int pages = pages(list.size(), slots.size()), page = clamp(state.page, 0, pages - 1);
		for (int i = page * slots.size(); i < Math.min(list.size(), (page + 1) * slots.size()); i++) {
			ItemStack item = item("gui.manage.items.koth", player, list.get(i), null, null);
			if (item != null)
				inventory.setItem(slots.get(i - page * slots.size()), item);
		}
		int last = inventory.getSize() - 1;
		int previous = cfg().getInt("gui.manage.items.previous.slot", last - 8);
		int close = cfg().getInt("gui.manage.items.close.slot", last - 4);
		int next = cfg().getInt("gui.manage.items.next.slot", last);
		if (page > 0)
			set(inventory, "gui.manage.items.previous", previous, player, null, null, null);
		set(inventory, "gui.manage.items.close", close, player, null, null, null);
		if (page < pages - 1)
			set(inventory, "gui.manage.items.next", next, player, null, null, null);
	}

	private void renderSettings(Player player, Inventory inventory, KothDefinition koth) {
		if (koth == null)
			return;
		for (String key : Arrays.asList("status", "rename", "region", "time", "rewards", "points", "schedule")) {
			String p = "gui.settings.items." + key;
			int slot = cfg().getInt(p + ".slot", -1);
			if (slot >= 0 && slot < inventory.getSize())
				set(inventory, p, slot, player, koth, null, null);
		}
		int last = inventory.getSize() - 1;
		set(inventory, "gui.settings.items.back", cfg().getInt("gui.settings.items.back.slot", last - 8), player, koth,
				null, null);
		set(inventory, "gui.settings.items.close", cfg().getInt("gui.settings.items.close.slot", last - 4), player,
				koth, null, null);
	}

	private void renderCommands(Player player, Inventory inventory, MenuState state, KothDefinition koth) {
		if (koth == null)
			return;
		ConfigurationSection commands = koth.getYaml().getConfigurationSection("rewards.commands");
		List<String> ids = commands == null ? new ArrayList<String>() : new ArrayList<>(commands.getKeys(false));
		ids.sort(Comparator.comparingInt(this::integer));
		List<Integer> slots = contentSlots(inventory.getSize(), "gui.reward-commands.items", true);
		int pages = pages(ids.size(), slots.size()), page = clamp(state.page, 0, pages - 1);
		for (int i = page * slots.size(); i < Math.min(ids.size(), (page + 1) * slots.size()); i++) {
			String id = ids.get(i);
			ItemStack item = item("gui.reward-commands.items.command", player, koth, id, commands.getString(id));
			if (item != null)
				inventory.setItem(slots.get(i - page * slots.size()), item);
		}
		renderListNavigation(inventory, "gui.reward-commands.items", page, pages, player, koth);
	}

	private void renderSchedules(Player player, Inventory inventory, MenuState state, KothDefinition koth) {
		if (koth == null)
			return;
		List<KothScheduleManager.Schedule> list = schedulesFor(koth);
		List<Integer> slots = contentSlots(inventory.getSize(), "gui.schedule-list.items", true);
		int pages = pages(list.size(), slots.size()), page = clamp(state.page, 0, pages - 1);
		for (int i = page * slots.size(); i < Math.min(list.size(), (page + 1) * slots.size()); i++) {
			KothScheduleManager.Schedule schedule = list.get(i);
			ItemStack item = item("gui.schedule-list.items.schedule", player, koth, String.valueOf(schedule.id), null,
					schedule);
			if (item != null)
				inventory.setItem(slots.get(i - page * slots.size()), item);
		}
		renderListNavigation(inventory, "gui.schedule-list.items", page, pages, player, koth);
	}

	private void renderListNavigation(Inventory inventory, String base, int page, int pages, Player player,
			KothDefinition koth) {
		int last = inventory.getSize() - 1;
		int left = cfg().getInt(base + (page == 0 ? ".back.slot" : ".previous.slot"), last - 8);
		int close = cfg().getInt(base + ".close.slot", last - 4);
		int right = cfg().getInt(base + ".next.slot", last);
		if (page == 0)
			set(inventory, base + ".back", left, player, koth, null, null);
		else
			set(inventory, base + ".previous", left, player, koth, null, null);
		set(inventory, base + ".close", close, player, koth, null, null);
		if (page < pages - 1)
			set(inventory, base + ".next", right, player, koth, null, null);
	}

	private List<Integer> contentSlots(int size, String itemsPath, boolean reserveNavigation) {
		List<Integer> slots = new ArrayList<>();
		boolean filler = cfg().getBoolean("gui.filler.enabled", false);
		int rows = size / 9;
		Set<Integer> reserved = new HashSet<>();
		if (reserveNavigation) {
			for (String key : Arrays.asList("back", "previous", "close", "next")) {
				String slotPath = itemsPath + "." + key + ".slot";
				if (cfg().contains(slotPath))
					reserved.add(cfg().getInt(slotPath));
			}
		}
		if (filler) {
			for (int row = 1; row < rows - 1; row++)
				for (int col = 1; col < 8; col++) {
					int slot = row * 9 + col;
					if (!reserved.contains(slot))
						slots.add(slot);
				}
		} else {
			// Keep the entire last row for navigation controls, even when the filler is
			// disabled.
			int contentLimit = reserveNavigation ? Math.max(0, (rows - 1) * 9) : size;
			for (int slot = 0; slot < contentLimit; slot++)
				if (!reserved.contains(slot))
					slots.add(slot);
		}
		return slots;
	}

	private void fill(Inventory inventory) {
		if (!cfg().getBoolean("gui.filler.enabled", false))
			return;
		ItemStack filler = item("gui.filler", null, null, null, null);
		if (filler == null)
			return;
		int rows = inventory.getSize() / 9;
		for (int slot = 0; slot < inventory.getSize(); slot++) {
			int row = slot / 9;
			int column = slot % 9;
			boolean border = row == 0 || row == rows - 1 || column == 0 || column == 8;
			if (border && inventory.getItem(slot) == null)
				inventory.setItem(slot, filler.clone());
		}
	}

	private void set(Inventory inventory, String path, int slot, Player player, KothDefinition koth, String id,
			String command) {
		if (slot < 0 || slot >= inventory.getSize())
			return;
		ItemStack item = item(path, player, koth, id, command);
		if (item != null)
			inventory.setItem(slot, item);
	}

	private ItemStack item(String path, Player player, KothDefinition koth, String id, String command) {
		return item(path, player, koth, id, command, null);
	}

	private ItemStack item(String path, Player player, KothDefinition koth, String id, String command,
			KothScheduleManager.Schedule schedule) {
		Material material = material(cfg().getString(path + ".material"));
		if (material == null || material == Material.AIR)
			return null;
		ItemStack stack = new ItemStack(material, 1, (short) cfg().getInt(path + ".data", 0));
		ItemMeta meta = stack.getItemMeta();
		if (meta == null)
			return stack;
		String name = cfg().getString(path + ".name");
		if (name != null)
			meta.setDisplayName(color(expand(name, player, koth, id, command, schedule)));
		List<String> lore = cfg().getStringList(path + ".lore");
		if (lore != null && !lore.isEmpty()) {
			List<String> lines = new ArrayList<>();
			for (String line : lore)
				lines.add(color(expand(line, player, koth, id, command, schedule)));
			meta.setLore(lines);
		}
		stack.setItemMeta(meta);
		return stack;
	}

	private String expand(String input, Player player, KothDefinition koth, String id, String command,
			KothScheduleManager.Schedule schedule) {
		String value = input == null ? "" : input;
		if (koth != null) {
			value = value.replace("<name>", koth.getName());
			if (id == null)
				value = value.replace("<id>", String.valueOf(koth.getId()));
			value = value.replace("<status>", koth.isEnabled() ? "&aEnabled" : "&cDisabled");
			value = value.replace("<running>",
					messages.get(koths.isActive(koth.getId()) ? "running.in-progress" : "running.not-started"));
			value = value.replace("<world>", safe(koth.getWorldName()));
			value = value.replace("<point_1>", location(koth.getPoint1())).replace("<point_2>",
					location(koth.getPoint2()));
			value = value.replace("<center>", location(koth.getCenter()));
			// Schedule entries own their duration placeholders; do not replace them with
			// KoTH defaults first.
			if (schedule == null) {
				value = value.replace("<capture_duration>", String.valueOf(koth.getCaptureSeconds()));
				value = value.replace("<max_duration>", String.valueOf(koth.getMaxDurationSeconds()));
			}
			ConfigurationSection commandSection = koth.getYaml().getConfigurationSection("rewards.commands");
			int commandCount = commandSection == null ? 0 : commandSection.getKeys(false).size();
			List<?> rewardItems = koth.getYaml().getList("rewards.items", Collections.emptyList());
			value = value.replace("<item_rewards>",
					rewardItems.isEmpty() ? "&cNone" : String.valueOf(rewardItems.size()));
			value = value.replace("<command_rewards>", commandCount == 0 ? "&cNone" : String.valueOf(commandCount));
			value = value.replace("<points>", points(koth)).replace("<type>",
					koth.hasCustomClanPoints() ? "custom" : "default");
			int count = schedulesFor(koth).size();
			value = value.replace("<schedules>", String.valueOf(count));
		}
		if (id != null)
			value = value.replace("<id>", id);
		if (command != null)
			value = value.replace("<command>", command);
		if (schedule != null && koth != null) {
			value = value.replace("<day>", schedule.day).replace("<time>", schedule.time);
			value = value.replace("<capture_duration>",
					(schedule.captureSeconds > 0 ? schedule.captureSeconds : koth.getCaptureSeconds()) + "s");
			value = value.replace("<max_duration>",
					(schedule.maxDurationSeconds > 0 ? schedule.maxDurationSeconds : koth.getMaxDurationSeconds())
							+ "s");
		}
		return value;
	}

	private String points(KothDefinition koth) {
		if (koth.hasCustomClanPoints())
			return String.format(Locale.US, "%.2f", koth.getCustomClanPoints());
		me.gdib.core.modules.clans.config.ClansConfig config = context
				.getOptionalService(me.gdib.core.modules.clans.config.ClansConfig.class).orElse(null);
		return config == null ? "&cNone" : String.format(Locale.US, "%.2f", config.getKothPoints());
	}

	private String location(Location location) {
		return location == null || location.getWorld() == null ? "&cNone"
				: location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ();
	}

	private String safe(String value) {
		return value == null || value.trim().isEmpty() ? "&cNone" : value;
	}

	private String color(String value) {
		return ChatColor.translateAlternateColorCodes('&', value == null ? "" : value);
	}

	private void sendConfigured(Player player, String path) {
		player.sendMessage(messages.get(path));
	}

	private Material material(String value) {
		if (value == null)
			return null;
		try {
			return Material.valueOf(value.toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException ex) {
			context.getPlugin().getLogger().warning("[KoTH] Invalid material '" + value + "' in menus.yml.");
			return null;
		}
	}

	private int pages(int count, int capacity) {
		return Math.max(1, (count + Math.max(1, capacity) - 1) / Math.max(1, capacity));
	}

	private int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private int integer(String value) {
		try {
			return Integer.parseInt(value);
		} catch (NumberFormatException ex) {
			return Integer.MAX_VALUE;
		}
	}

	private int commandCount(KothDefinition koth) {
		ConfigurationSection section = koth.getYaml().getConfigurationSection("rewards.commands");
		return section == null ? 0 : section.getKeys(false).size();
	}

	private List<KothScheduleManager.Schedule> schedulesFor(KothDefinition koth) {
		List<KothScheduleManager.Schedule> list = new ArrayList<>();
		for (KothScheduleManager.Schedule schedule : schedules.getAll())
			if (schedule.kothId == koth.getId())
				list.add(schedule);
		list.sort(Comparator.comparingInt(schedule -> schedule.id));
		return list;
	}

	private void validateConfiguration() {
		FileConfiguration config = cfg();
		for (String menu : Arrays.asList("manage", "settings", "reward-commands", "schedule-list")) {
			String base = "gui." + menu;
			int rows = config.getInt(base + ".rows", 0);
			if (rows < 3 || rows > 6)
				throw new IllegalStateException("[KoTH] Invalid rows at " + base + ".rows (expected 3-6).");
			ConfigurationSection items = config.getConfigurationSection(base + ".items");
			if (items == null)
				throw new IllegalStateException("[KoTH] Missing menu items at " + base + ".items");
			for (String key : items.getKeys(false)) {
				String itemPath = base + ".items." + key;
				if (config.contains(itemPath + ".material")) {
					Material configured = material(config.getString(itemPath + ".material"));
					if (configured == null || configured == Material.AIR)
						throw new IllegalStateException("[KoTH] Invalid material at " + itemPath + ".material");
				}
				if (config.contains(itemPath + ".slot")) {
					int slot = config.getInt(itemPath + ".slot");
					if (slot < 0 || slot >= rows * 9)
						throw new IllegalStateException("[KoTH] Invalid slot at " + itemPath + ".slot");
				}
			}
			if (menu.equals("settings")) {
				Set<Integer> occupied = new HashSet<>();
				for (String key : Arrays.asList("status", "rename", "region", "time", "rewards", "points", "schedule",
						"back", "close")) {
					int slot = config.getInt(base + ".items." + key + ".slot", -1);
					if (slot < 0 || slot >= rows * 9 || !occupied.add(slot))
						throw new IllegalStateException(
								"[KoTH] Invalid or duplicated settings slot at " + base + ".items." + key);
				}
			}
			if (menu.equals("manage") || menu.equals("reward-commands") || menu.equals("schedule-list")) {
				int previous = config.getInt(base + ".items.previous.slot",
						config.getInt(base + ".items.back.slot", rows * 9 - 9));
				int back = config.getInt(base + ".items.back.slot", previous);
				int close = config.getInt(base + ".items.close.slot", rows * 9 - 5);
				int next = config.getInt(base + ".items.next.slot", rows * 9 - 1);
				if (previous < 0 || previous >= rows * 9 || back < 0 || back >= rows * 9 || close < 0
						|| close >= rows * 9 || next < 0 || next >= rows * 9 || previous == close || previous == next
						|| close == next)
					throw new IllegalStateException("[KoTH] Invalid navigation slots at " + base + ".items");
			}
		}
		if (config.getBoolean("gui.filler.enabled", false)) {
			Material filler = material(config.getString("gui.filler.material", "STAINED_GLASS_PANE"));
			if (filler == null || filler == Material.AIR)
				throw new IllegalStateException("[KoTH] Invalid filler material.");
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onClick(InventoryClickEvent event) {
		if (!(event.getInventory().getHolder() instanceof MenuHolder))
			return;
		event.setCancelled(true);
		if (!(event.getWhoClicked() instanceof Player))
			return;
		Player player = (Player) event.getWhoClicked();
		MenuHolder holder = (MenuHolder) event.getInventory().getHolder();
		if (!holder.owner.equals(player.getUniqueId()) || event.getRawSlot() < 0
				|| event.getRawSlot() >= event.getInventory().getSize())
			return;
		if (!player.hasPermission("gdibcore.koth.manage")) {
			player.closeInventory();
			return;
		}
		int slot = event.getRawSlot(), last = event.getInventory().getSize() - 1;
		MenuState state = holder.state;
		if (state.type == Type.MANAGE) {
			clickManage(player, state, slot, last, event.getInventory());
			return;
		}
		KothDefinition koth = koths.get(state.kothId);
		if (koth == null) {
			openManage(player);
			return;
		}
		if (state.type == Type.SETTINGS)
			clickSettings(player, event, koth, slot, last);
		else if (state.type == Type.COMMANDS)
			clickCommands(player, event, koth, state, slot, last);
		else
			clickSchedules(player, event, koth, state, slot, last);
	}

	private void clickManage(Player player, MenuState state, int slot, int last, Inventory inventory) {
		if (slot == cfg().getInt("gui.manage.items.close.slot", last - 4)
				&& hasAction("gui.manage.items.close", "close")) {
			player.closeInventory();
			return;
		}
		List<KothDefinition> list = new ArrayList<>(koths.getDefinitions());
		list.sort(Comparator.comparingInt(KothDefinition::getId));
		List<Integer> slots = contentSlots(inventory.getSize(), "gui.manage.items", true);
		int pageCount = pages(list.size(), slots.size());
		if (slot == cfg().getInt("gui.manage.items.previous.slot", last - 8) && state.page > 0
				&& hasAction("gui.manage.items.previous", "previous-page")) {
			open(player, new MenuState(Type.MANAGE, -1, state.page - 1), false);
			return;
		}
		if (slot == cfg().getInt("gui.manage.items.next.slot", last) && state.page < pageCount - 1
				&& hasAction("gui.manage.items.next", "next-page")) {
			open(player, new MenuState(Type.MANAGE, -1, state.page + 1), false);
			return;
		}
		int local = slots.indexOf(slot), index = state.page * slots.size() + local;
		if (local >= 0 && index >= 0 && index < list.size() && hasAction("gui.manage.items.koth", "manage-koth"))
			open(player, new MenuState(Type.SETTINGS, list.get(index).getId(), 0), true);
	}

	private boolean hasAction(String itemPath, String expected) {
		return expected.equalsIgnoreCase(cfg().getString(itemPath + ".action", ""));
	}

	private String action(String itemPath, InventoryClickEvent event) {
		String clickPath = itemPath + (event.isRightClick() ? ".right-click" : ".left-click");
		if (cfg().contains(clickPath))
			return cfg().getString(clickPath, "");
		return cfg().getString(itemPath + ".action", "");
	}

	private void clickSettings(Player player, InventoryClickEvent event, KothDefinition koth, int slot, int last) {
		FileConfiguration config = cfg();
		if (slot == config.getInt("gui.settings.items.back.slot", last - 8)
				&& hasAction("gui.settings.items.back", "back")) {
			back(player);
			return;
		}
		if (slot == config.getInt("gui.settings.items.close.slot", last - 4)
				&& hasAction("gui.settings.items.close", "close")) {
			player.closeInventory();
			return;
		}
		if (slot == config.getInt("gui.settings.items.status.slot", 10)
				&& "toggle-status".equals(action("gui.settings.items.status", event))) {
			boolean enabled = !koth.isEnabled();
			if (!enabled)
				koths.stop(koth.getId(), true);
			koth.setEnabled(enabled);
			messages.send(player, enabled ? "koth.enable.success" : "koth.disable.success",
					Collections.singletonMap("koth", koth.getName()));
			refresh(player, Type.SETTINGS, koth, 0);
		} else if (slot == config.getInt("gui.settings.items.rename.slot", 11)
				&& "rename".equals(action("gui.settings.items.rename", event)))
			beginInput(player, Input.RENAME, koth, null, 0, "rename");
		else if (slot == config.getInt("gui.settings.items.region.slot", 12)) {
			if ("give-wand".equals(action("gui.settings.items.region", event))) {
				koths.giveWand(player, koth);
				sendConfigured(player, "koth.wand.received");
			} else {
				if (!"teleport".equals(action("gui.settings.items.region", event)))
					return;
				if (!player.hasPermission("gdibcore.koth.teleport")) {
					sendConfigured(player, "general.no-permission");
					return;
				}
				Location center = koth.getCenter();
				if (center == null)
					sendConfigured(player, "koth.errors.no-region");
				else {
					player.teleport(center.clone().add(0.5, 1.0, 0.5));
					messages.send(player, "koth.teleport.success", Collections.singletonMap("koth", koth.getName()));
				}
			}
			refresh(player, Type.SETTINGS, koth, 0);
		} else if (slot == config.getInt("gui.settings.items.time.slot", 13)) {
			String selected = action("gui.settings.items.time", event);
			if ("edit-capture-duration".equals(selected))
				beginInput(player, Input.CAPTURE, koth, null, 0, "capture");
			else if ("edit-maximum-duration".equals(selected))
				beginInput(player, Input.MAXIMUM, koth, null, 0, "maximum");
		} else if (slot == config.getInt("gui.settings.items.rewards.slot", 14)) {
			String selected = action("gui.settings.items.rewards", event);
			if (!player.hasPermission("gdibcore.koth.rewards")) {
				sendConfigured(player, "general.no-permission");
				return;
			}
			if ("open-command-rewards".equals(selected))
				open(player, new MenuState(Type.COMMANDS, koth.getId(), 0), true);
			else if ("open-item-rewards".equals(selected)) {
				UUID playerId = player.getUniqueId();
				transitioning.add(playerId);
				rewardMenus.open(player, koth, true,
						() -> open(player, new MenuState(Type.SETTINGS, koth.getId(), 0), false));
			}
		} else if (slot == config.getInt("gui.settings.items.points.slot", 15)) {
			String selected = action("gui.settings.items.points", event);
			if ("reset-points".equals(selected)) {
				koth.resetCustomClanPoints();
				messages.send(player, "koth.points.reset", Collections.singletonMap("koth", koth.getName()));
				refresh(player, Type.SETTINGS, koth, 0);
			} else if ("edit-points".equals(selected))
				beginInput(player, Input.POINTS, koth, null, 0, "points");
		} else if (slot == config.getInt("gui.settings.items.schedule.slot", 16)
				&& "open-schedule-list".equals(action("gui.settings.items.schedule", event))) {
			if (!player.hasPermission("gdibcore.koth.schedule")) {
				sendConfigured(player, "general.no-permission");
				return;
			}
			open(player, new MenuState(Type.SCHEDULES, koth.getId(), 0), true);
		}
	}

	private void clickCommands(Player player, InventoryClickEvent event, KothDefinition koth, MenuState state, int slot,
			int last) {
		if (!player.hasPermission("gdibcore.koth.rewards")) {
			sendConfigured(player, "general.no-permission");
			player.closeInventory();
			return;
		}
		if (slot == cfg().getInt("gui.reward-commands.items.close.slot", last - 4)
				&& hasAction("gui.reward-commands.items.close", "close")) {
			player.closeInventory();
			return;
		}
		if (slot == cfg().getInt("gui.reward-commands.items.back.slot", last - 8) && state.page == 0
				&& hasAction("gui.reward-commands.items.back", "back")) {
			back(player);
			return;
		}
		ConfigurationSection section = koth.getYaml().getConfigurationSection("rewards.commands");
		List<String> ids = section == null ? new ArrayList<String>() : new ArrayList<>(section.getKeys(false));
		ids.sort(Comparator.comparingInt(this::integer));
		List<Integer> slots = contentSlots(event.getInventory().getSize(), "gui.reward-commands.items", true);
		int count = pages(ids.size(), slots.size());
		if (slot == cfg().getInt("gui.reward-commands.items.previous.slot", last - 8) && state.page > 0
				&& hasAction("gui.reward-commands.items.previous", "previous-page")) {
			open(player, new MenuState(Type.COMMANDS, koth.getId(), state.page - 1), false);
			return;
		}
		if (slot == cfg().getInt("gui.reward-commands.items.next.slot", last) && state.page < count - 1
				&& hasAction("gui.reward-commands.items.next", "next-page")) {
			open(player, new MenuState(Type.COMMANDS, koth.getId(), state.page + 1), false);
			return;
		}
		int local = slots.indexOf(slot), index = state.page * slots.size() + local;
		if (local < 0 || index < 0 || index >= ids.size())
			return;
		String id = ids.get(index);
		String selected = action("gui.reward-commands.items.command", event);
		if ("delete-command".equals(selected)) {
			koth.getYaml().set("rewards.commands." + id, null);
			koth.save();
			sendConfigured(player, "koth.rewards.command-removed");
			refresh(player, Type.COMMANDS, koth, state.page);
		} else if ("edit-command".equals(selected))
			beginInput(player, Input.COMMAND, koth, id, state.page, "command");
	}

	private void clickSchedules(Player player, InventoryClickEvent event, KothDefinition koth, MenuState state,
			int slot, int last) {
		if (!player.hasPermission("gdibcore.koth.schedule")) {
			sendConfigured(player, "general.no-permission");
			player.closeInventory();
			return;
		}
		if (slot == cfg().getInt("gui.schedule-list.items.close.slot", last - 4)
				&& hasAction("gui.schedule-list.items.close", "close")) {
			player.closeInventory();
			return;
		}
		if (slot == cfg().getInt("gui.schedule-list.items.back.slot", last - 8) && state.page == 0
				&& hasAction("gui.schedule-list.items.back", "back")) {
			back(player);
			return;
		}
		List<KothScheduleManager.Schedule> list = schedulesFor(koth);
		List<Integer> slots = contentSlots(event.getInventory().getSize(), "gui.schedule-list.items", true);
		int count = pages(list.size(), slots.size());
		if (slot == cfg().getInt("gui.schedule-list.items.previous.slot", last - 8) && state.page > 0
				&& hasAction("gui.schedule-list.items.previous", "previous-page")) {
			open(player, new MenuState(Type.SCHEDULES, koth.getId(), state.page - 1), false);
			return;
		}
		if (slot == cfg().getInt("gui.schedule-list.items.next.slot", last) && state.page < count - 1
				&& hasAction("gui.schedule-list.items.next", "next-page")) {
			open(player, new MenuState(Type.SCHEDULES, koth.getId(), state.page + 1), false);
			return;
		}
		int local = slots.indexOf(slot), index = state.page * slots.size() + local;
		if (local < 0 || index < 0 || index >= list.size())
			return;
		KothScheduleManager.Schedule schedule = list.get(index);
		String selected = action("gui.schedule-list.items.schedule", event);
		if ("delete-schedule".equals(selected)) {
			schedules.delete(schedule.id);
			sendConfigured(player, "koth.schedule.deleted");
			refresh(player, Type.SCHEDULES, koth, state.page);
		} else if ("edit-schedule".equals(selected))
			beginInput(player, Input.SCHEDULE, koth, String.valueOf(schedule.id), state.page, "schedule");
	}

	private void refresh(Player player, Type type, KothDefinition koth, int page) {
		open(player, new MenuState(type, koth.getId(), page), false);
	}

	private void back(Player player) {
		Deque<MenuState> stack = history.get(player.getUniqueId());
		if (stack == null || stack.isEmpty()) {
			openManage(player);
			return;
		}
		MenuState previous = stack.pop();
		if (stack.isEmpty())
			history.remove(player.getUniqueId());
		open(player, previous, false);
	}

	private void beginInput(Player player, Input type, KothDefinition koth, String entryId, int page, String key) {
		cancelInput(player.getUniqueId());
		int timeout = Math.max(1, context.getModuleConfig().getConfig().getInt("settings.input.timeout", 15));
		PendingInput pending = new PendingInput(type, koth.getId(), entryId, page,
				System.currentTimeMillis() + timeout * 1000L);
		inputs.put(player.getUniqueId(), pending);
		closingForInput.add(player.getUniqueId());
		player.closeInventory();
		pending.taskId = Bukkit.getScheduler()
				.runTaskLater(context.getPlugin(), () -> expire(player.getUniqueId(), pending), timeout * 20L)
				.getTaskId();
		Map<String, String> values = new HashMap<>();
		values.put("koth", koth.getName());
		values.put("timeout", String.valueOf(timeout));
		values.put("id", entryId == null ? "" : entryId);
		sendInputInstruction(player, key, values);
		messages.send(player, "koth.gui.input.cancel-hint", values);
		if (type == Input.CAPTURE || type == Input.MAXIMUM)
			messages.send(player, "koth.gui.input.reset-hint", values);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onChat(AsyncPlayerChatEvent event) {
		PendingInput pending = inputs.get(event.getPlayer().getUniqueId());
		if (pending == null)
			return;
		event.setCancelled(true);
		event.getRecipients().clear();
		String message = event.getMessage();
		Bukkit.getScheduler().runTask(context.getPlugin(), () -> processInput(event.getPlayer(), pending, message));
	}

	private void processInput(Player player, PendingInput pending, String raw) {
		UUID id = player.getUniqueId();
		if (inputs.get(id) != pending || !player.isOnline())
			return;
		if (System.currentTimeMillis() > pending.expiresAt) {
			expire(id, pending);
			return;
		}
		String value = raw == null ? "" : raw.trim();
		if ("cancel".equalsIgnoreCase(value)) {
			cancelInput(id);
			sendConfigured(player, "koth.gui.input.cancelled");
			reopen(player, pending);
			return;
		}
		KothDefinition koth = koths.get(pending.kothId);
		if (koth == null) {
			cancelInput(id);
			openManage(player);
			return;
		}
		try {
			switch (pending.type) {
			case RENAME: {
				String oldName = koth.getName();
				koths.rename(koth, value);
				Map<String, String> renamed = new HashMap<>();
				renamed.put("old", oldName);
				renamed.put("koth", koth.getName());
				messages.send(player, "koth.rename.success", renamed);
				break;
			}
			case CAPTURE:
				int captureSeconds = "reset".equalsIgnoreCase(value) ? koth.getDefaultCaptureSeconds()
						: Integer.parseInt(value);
				koth.setCaptureSeconds(captureSeconds);
				Map<String, String> updated = new HashMap<>();
				updated.put("type", "Capture");
				updated.put("koth", koth.getName());
				updated.put("duration", String.valueOf(captureSeconds));
				messages.send(player, "koth.time.updated", updated);
				break;
			case MAXIMUM:
				int maximumSeconds = "reset".equalsIgnoreCase(value) ? koth.getDefaultMaxDurationSeconds()
						: Integer.parseInt(value);

				koth.setMaxDurationSeconds(maximumSeconds);

				Map<String, String> maximumUpdated = new HashMap<>();
				maximumUpdated.put("type", "Maximum");
				maximumUpdated.put("koth", koth.getName());
				maximumUpdated.put("duration", String.valueOf(maximumSeconds));

				messages.send(player, "koth.time.updated", maximumUpdated);
				break;
			case POINTS:
				koth.setCustomClanPoints(Double.parseDouble(value));
				messages.send(player, "koth.points.set", new HashMap<String, String>() {
					{
						put("koth", koth.getName());
						put("amount", value);
					}
				});
				break;
			case COMMAND:
				if (value.isEmpty())
					throw new IllegalArgumentException("empty");
				String commandPath = "rewards.commands." + pending.entryId;
				// GUI editing must only replace an existing command ID, never create a new
				// entry.
				if (pending.entryId == null || !koth.getYaml().contains(commandPath))
					throw new IllegalArgumentException("unknown-command-id");
				koth.getYaml().set(commandPath, value);
				koth.save();
				Map<String, String> commandUpdated = new HashMap<>();
				commandUpdated.put("id", pending.entryId);
				messages.send(player, "koth.rewards.command-updated", commandUpdated);
				break;
			case SCHEDULE:
				String[] parts = value.split("\\s+");
				int scheduleId = Integer.parseInt(pending.entryId);
				if (parts.length == 2) {
					schedules.editDateTime(scheduleId, parts[0], parts[1]);
				} else if (parts.length == 4) {
					schedules.editComplete(scheduleId, parts[0], parts[1], Integer.parseInt(parts[2]),
							Integer.parseInt(parts[3]));
				} else {
					throw new IllegalArgumentException("format");
				}
				Map<String, String> scheduleUpdated = new HashMap<>();
				scheduleUpdated.put("id", pending.entryId);
				scheduleUpdated.put("property", parts.length == 2 ? "day/time" : "schedule");
				scheduleUpdated.put("value", value);
				messages.send(player, "koth.schedule.edited", scheduleUpdated);
				break;
			}
			cancelInput(id);
			reopen(player, pending);
		} catch (NumberFormatException ex) {
			sendConfigured(player, "koth.gui.input.invalid");
			promptAgain(player, pending, koth);
		} catch (IllegalArgumentException ex) {
			if ("invalid-name".equals(ex.getMessage()))
				sendConfigured(player, "koth.errors.invalid-name");
			else if ("name-taken".equals(ex.getMessage()))
				sendConfigured(player, "koth.errors.name-taken");
			else
				sendConfigured(player, "koth.gui.input.invalid");
			promptAgain(player, pending, koth);
		} catch (RuntimeException ex) {
			sendConfigured(player, "koth.gui.input.failed");
			promptAgain(player, pending, koth);
		}
	}

	private void promptAgain(Player player, PendingInput pending, KothDefinition koth) {
		String key;
		switch (pending.type) {
		case RENAME:
			key = "rename";
			break;
		case CAPTURE:
			key = "capture";
			break;
		case MAXIMUM:
			key = "maximum";
			break;
		case POINTS:
			key = "points";
			break;
		case COMMAND:
			key = "command";
			break;
		default:
			key = "schedule";
			break;
		}
		Map<String, String> values = new HashMap<>();
		values.put("koth", koth.getName());
		values.put("timeout",
				String.valueOf(Math.max(0, (pending.expiresAt - System.currentTimeMillis() + 999L) / 1000L)));
		values.put("id", pending.entryId == null ? "" : pending.entryId);
		sendInputInstruction(player, key, values);
		messages.send(player, "koth.gui.input.cancel-hint", values);
		if (pending.type == Input.CAPTURE || pending.type == Input.MAXIMUM)
			messages.send(player, "koth.gui.input.reset-hint", values);
	}

	private void sendInputInstruction(Player player, String key, Map<String, String> values) {
		String path = "koth.gui.input." + key;
		if ("schedule".equals(key)) {
			List<String> lines = messages.getList(path);
			for (String line : lines)
				player.sendMessage(messages.format(line, values));
			return;
		}
		messages.send(player, path, values);
	}

	private void reopen(Player player, PendingInput pending) {
		KothDefinition koth = koths.get(pending.kothId);
		if (koth == null) {
			openManage(player);
			return;
		}
		Type type = pending.type == Input.COMMAND ? Type.COMMANDS
				: pending.type == Input.SCHEDULE ? Type.SCHEDULES : Type.SETTINGS;
		open(player, new MenuState(type, koth.getId(), pending.page), false);
	}

	private void expire(UUID id, PendingInput pending) {
		if (inputs.get(id) != pending)
			return;
		inputs.remove(id);
		Player player = Bukkit.getPlayer(id);
		if (player != null) {
			sendConfigured(player, "koth.gui.input.expired");
			reopen(player, pending);
		}
	}

	private void cancelInput(UUID id) {
		PendingInput pending = inputs.remove(id);
		if (pending != null)
			Bukkit.getScheduler().cancelTask(pending.taskId);
	}

	@EventHandler
	public void onClose(InventoryCloseEvent event) {
		if (!(event.getInventory().getHolder() instanceof MenuHolder))
			return;
		UUID id = event.getPlayer().getUniqueId();
		MenuHolder holder = (MenuHolder) event.getInventory().getHolder();
		if (active.get(id) == holder) {
			active.remove(id);
			if (!closingForInput.remove(id) && !transitioning.remove(id))
				history.remove(id);
		}
	}

	@EventHandler
	public void onDrag(InventoryDragEvent event) {
		if (event.getInventory().getHolder() instanceof MenuHolder)
			event.setCancelled(true);
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		UUID id = event.getPlayer().getUniqueId();
		cancelInput(id);
		active.remove(id);
		history.remove(id);
		closingForInput.remove(id);
		transitioning.remove(id);
	}

	public void shutdown() {
		for (UUID id : new ArrayList<>(inputs.keySet()))
			cancelInput(id);
		for (UUID id : new ArrayList<>(active.keySet())) {
			Player player = Bukkit.getPlayer(id);
			if (player != null)
				player.closeInventory();
		}
		active.clear();
		history.clear();
		closingForInput.clear();
		transitioning.clear();
	}
}
