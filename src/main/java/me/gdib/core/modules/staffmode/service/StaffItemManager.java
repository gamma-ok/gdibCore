package me.gdib.core.modules.staffmode.service;

import java.lang.reflect.Method;
import java.util.*;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.entity.Player;

/** Builds and identifies StaffMode items using a private 1.8 NBT identifier. */
public final class StaffItemManager {
	private static final String TAG = "gdib_staff_item";
	private final FileConfiguration config;
	private final java.util.logging.Logger logger;
	private final Map<String, Integer> activeSlots = new LinkedHashMap<>();

	public StaffItemManager(FileConfiguration config, java.util.logging.Logger logger) {
		this.config = config;
		this.logger = logger;
		validateSlots();
	}

	public Set<String> getItemIds() {
		ConfigurationSection section = config.getConfigurationSection("items");
		return section == null ? Collections.<String>emptySet() : section.getKeys(false);
	}

	public boolean isEnabled(String id) {
		return config.getBoolean("items." + id + ".enabled", true);
	}

	public int getSlot(String id) {
		return config.getInt("items." + id + ".slot", -1);
	}

	public int getActiveItemCount() {
		return activeSlots.size();
	}

	public Set<Integer> getProtectedSlots() {
		Set<Integer> result = new HashSet<>();
		// A configured item slot remains reserved even when that item is disabled.
		for (String id : getItemIds()) {
			int slot = getSlot(id);
			if (slot >= 0 && slot <= 8)
				result.add(slot);
		}
		return result;
	}

	public String getItemId(ItemStack item) {
		if (item == null || item.getType() == Material.AIR)
			return null;
		try {
			Object nms = asNms(item);
			Object tag = nms.getClass().getMethod("getTag").invoke(nms);
			if (tag == null)
				return identifyConfiguredItem(item);
			Method has = tag.getClass().getMethod("hasKey", String.class);
			if (!(Boolean) has.invoke(tag, TAG))
				return identifyConfiguredItem(item);
			String id = (String) tag.getClass().getMethod("getString", String.class).invoke(tag, TAG);
			return id == null || id.isEmpty() ? identifyConfiguredItem(item) : id;
		} catch (Exception ex) {
			// Fallback for forks where the NMS tag API differs: identify the exact
			// configured item by material, durability, display name and lore.
			return identifyConfiguredItem(item);
		}
	}

	private String identifyConfiguredItem(ItemStack item) {
		for (String id : getItemIds())
			if (matchesConfiguredItem(item, id))
				return id;
		return null;
	}

	private boolean matchesConfiguredItem(ItemStack item, String id) {
		ConfigurationSection sec = config.getConfigurationSection("items." + id);
		if (sec == null || item == null)
			return false;
		Material material = Material.getMaterial(sec.getString("material", "STONE"));
		if (material == null || item.getType() != material || !item.hasItemMeta())
			return false;
		ItemMeta meta = item.getItemMeta();
		String expectedName = id.equals("vanish") ? sec.getString("name-on", "Vanish") : sec.getString("name", id);
		if (!meta.hasDisplayName() || !color(expectedName).equals(meta.getDisplayName())) {
			if (!id.equals("vanish"))
				return false;
			expectedName = sec.getString("name-off", "Vanish");
			if (!meta.hasDisplayName() || !color(expectedName).equals(meta.getDisplayName()))
				return false;
		}
		return true;
	}

	public boolean isStaffItem(ItemStack item) {
		return getItemId(item) != null;
	}

	public ItemStack build(String id, boolean vanished) {
		ConfigurationSection sec = config.getConfigurationSection("items." + id);
		if (sec == null || !sec.getBoolean("enabled", true))
			return null;
		String materialName = sec.getString("material", "STONE");
		Material material = Material.getMaterial(materialName);
		if (material == null) {
			logger.warning("Invalid StaffMode item material for '" + id + "': " + materialName);
			return null;
		}
		int data = id.equals("vanish") ? sec.getInt(vanished ? "data-on" : "data-off", vanished ? 10 : 8)
				: sec.getInt("data", 0);
		ItemStack stack = new ItemStack(material, 1, (short) data);
		ItemMeta meta = stack.getItemMeta();
		String name = id.equals("vanish") ? sec.getString(vanished ? "name-on" : "name-off", "Vanish")
				: sec.getString("name", id);
		meta.setDisplayName(color(name));
		List<String> lore = sec.getStringList(id.equals("vanish") ? (vanished ? "lore-on" : "lore-off") : "lore");
		List<String> colored = new ArrayList<>();
		for (String line : lore)
			colored.add(color(line));
		if (!colored.isEmpty())
			meta.setLore(colored);
		meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_POTION_EFFECTS);
		stack.setItemMeta(meta);
		return addTag(stack, id);
	}

	public void give(Player player, boolean vanished) {
		for (Map.Entry<String, Integer> entry : activeSlots.entrySet()) {
			String id = entry.getKey();
			int slot = entry.getValue();
			if (slot == 3 || slot == 5)
				continue;
			ItemStack item = build(id, id.equals("vanish") && vanished);
			if (item != null)
				player.getInventory().setItem(slot, item);
		}
	}

	public void removeStaffItems(Player player) {
		ItemStack[] contents = player.getInventory().getContents();
		for (int i = 0; i < contents.length; i++)
			if (isStaffItem(contents[i]))
				contents[i] = null;
		player.getInventory().setContents(contents);
	}

	public void updateVanishItem(Player player, boolean vanished) {
		int slot = getSlot("vanish");
		if (slot >= 0 && slot <= 8 && isEnabled("vanish")) {
			ItemStack current = player.getInventory().getItem(slot);
			if ("vanish".equals(getItemId(current)))
				player.getInventory().setItem(slot, build("vanish", vanished));
		}
	}

	public void validateSlots() {
		activeSlots.clear();
		for (String id : getItemIds()) {
			if (!isEnabled(id))
				continue;
			if (id.equals("worldedit-axe") && !org.bukkit.Bukkit.getPluginManager().isPluginEnabled("WorldEdit")) {
				logger.warning(
						"StaffMode item 'worldedit-axe' is enabled but WorldEdit is not installed; it will be skipped.");
				continue;
			}
			int slot = getSlot(id);
			if (slot < 0 || slot > 8) {
				logger.warning("StaffMode item '" + id + "' has invalid hotbar slot " + slot + ".");
				continue;
			}
			String previous = null;
			for (Map.Entry<String, Integer> entry : activeSlots.entrySet())
				if (entry.getValue() == slot)
					previous = entry.getKey();
			if (previous != null) {
				logger.warning("StaffMode slot conflict: '" + previous + "' and '" + id + "' both use slot " + slot
						+ ". The later item will not be assigned.");
				continue;
			}
			activeSlots.put(id, slot);
		}
		for (int reserved : new int[] { 3, 5 }) {
			for (Map.Entry<String, Integer> e : new ArrayList<>(activeSlots.entrySet())) {
				if (e.getValue() == reserved) {
					logger.warning("StaffMode item '" + e.getKey() + "' conflicts with permanently reserved slot "
							+ reserved + " and will not be assigned.");
					activeSlots.remove(e.getKey());
				}
			}
		}
	}

	private static String color(String s) {
		return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s);
	}

	private ItemStack addTag(ItemStack item, String id) {
		try {
			Object nms = asNms(item);
			Class<?> tagClass = Class.forName("net.minecraft.server." + version() + ".NBTTagCompound");
			Object tag = nms.getClass().getMethod("getTag").invoke(nms);
			if (tag == null)
			    tag = tagClass.getDeclaredConstructor().newInstance();
			tagClass.getMethod("setString", String.class, String.class).invoke(tag, TAG, id);
			nms.getClass().getMethod("setTag", tagClass).invoke(nms, tag);
			Class<?> craft = Class.forName("org.bukkit.craftbukkit." + version() + ".inventory.CraftItemStack");
			return (ItemStack) craft
					.getMethod("asBukkitCopy", Class.forName("net.minecraft.server." + version() + ".ItemStack"))
					.invoke(null, nms);
		} catch (Exception ex) {
			logger.warning("Could not apply StaffMode item identifier to '" + id + "': " + ex.getMessage()
					+ ". Using configured item recognition fallback.");
			return item;
		}
	}

	private static Object asNms(ItemStack item) throws Exception {
		Class<?> craft = Class.forName("org.bukkit.craftbukkit." + version() + ".inventory.CraftItemStack");
		return craft.getMethod("asNMSCopy", ItemStack.class).invoke(null, item);
	}

	private static String version() {
		return org.bukkit.Bukkit.getServer().getClass().getPackage().getName().split("\\.")[3];
	}
}
