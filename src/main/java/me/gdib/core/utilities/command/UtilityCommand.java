package me.gdib.core.utilities.command;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.event.inventory.InventoryType;

import me.gdib.core.common.command.*;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.kernel.CoreContext;
import me.gdib.core.utilities.service.GodState;
import me.gdib.core.utilities.listener.InventoryAccessListener;

/**
 * Shared implementation for lightweight, always-on administration and
 * convenience commands. Each instance is registered under one canonical command
 * name in plugin.yml.
 */
public final class UtilityCommand implements CoreCommand {
	private static final Map<UUID, Location> BACK = new ConcurrentHashMap<>();
	private static final Map<String, PendingClear> CLEAR_CONFIRM = new ConcurrentHashMap<>();

	private final CoreContext core;
	private final String name;

	public UtilityCommand(CoreContext core, String name) {
		this.core = Objects.requireNonNull(core, "CoreContext cannot be null.");
		this.name = Objects.requireNonNull(name, "Command name cannot be null.");
	}

	@Override
	public String getName() {
		return name;
	}

	@Override
	public String getDescription() {
		return "gdibCore utility command.";
	}

	@Override
	public String getUsage() {
		return usage(name);
	}

	@Override
	public String getUsage(CommandContext context) {
		return usage(name);
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		String[] a = context.getArguments();
		Player player = sender instanceof Player ? (Player) sender : null;
		try {
			switch (name) {
			case "itemstack":
				return itemstack(sender, player, a);
			case "itemrename":
				return itemrename(sender, player, a);
			case "itemlore":
				return itemlore(sender, player, a);
			case "enderchest":
				return enderchest(sender, player, a);
			case "checkinv":
				return checkinv(sender, player, a);
			case "feed":
				return restore(sender, player, a, false);
			case "heal":
				return restore(sender, player, a, true);
			case "workbench":
				return open(sender, player, a, "workbench");
			case "anvil":
				return open(sender, player, a, "anvil");
			case "ping":
				return ping(sender, player, a);
			case "tp":
				return teleport(sender, player, a);
			case "tphere":
				return tphere(sender, player, a);
			case "back":
				return back(sender, player, a);
			case "repair":
				return repair(sender, player, a);
			case "hat":
				return hat(sender, player, a);
			case "clearinventory":
				return clearInventory(sender, player, a);
			case "trash":
				return trash(player, a);
			case "near":
				return near(sender, player, a);
			case "speed":
				return speed(sender, player, a);
			case "skull":
				return skull(sender, player, a);
			case "helpop":
				return helpop(sender, a);
			case "day":
				return setTime(sender, player, a, 1000L);
			case "night":
				return setTime(sender, player, a, 13000L);
			case "time":
				return time(sender, player, a);
			case "broadcast":
				return broadcast(sender, a);
			case "kill":
				return kill(sender, a);
			case "killall":
				return killall(sender, a);
			case "god":
				return god(sender, player, a);
			case "effect":
				return effect(sender, player, a);
			case "weather":
				return weather(sender, player, a);
			case "top":
				return top(sender, player, a);
			case "exp":
				return exp(sender, player, a);
			case "sudo":
				return sudo(sender, a);
			case "enchant":
				return enchant(sender, player, a);
			default:
				return CommandResult.ERROR;
			}
		} catch (NumberFormatException ex) {
			send(sender, "general.invalid-number");
			return CommandResult.SUCCESS;
		} catch (IllegalArgumentException ex) {
			send(sender, "general.invalid-argument");
			return CommandResult.SUCCESS;
		}
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		String[] a = context.getArguments();
		List<String> online = new ArrayList<>();
		for (Player player : Bukkit.getOnlinePlayers())
			online.add(player.getName());
		if (a.length == 0)
			return Collections.emptyList();
		int index = a.length - 1;
		switch (name) {
		case "itemlore":
			return index == 0 ? Arrays.asList("add", "set", "clear") : Collections.emptyList();
		case "hat":
		case "feed":
		case "heal":
		case "ping":
		case "skull":
		case "enderchest":
		case "kill":
		case "checkinv":
		case "playtime":
		case "god":
		case "clearinventory":
		case "tphere":
			return index == 0 ? online : Collections.emptyList();
		case "speed":
			if (index == 0)
				return Arrays.asList("1", "2", "3", "5", "10");
			if (index == 1)
				return Arrays.asList("walk", "fly");
			return index == 2 ? online : Collections.emptyList();
		case "near":
			return index == 0 ? Arrays.asList("25", "50", "100", "150", "200") : Collections.emptyList();
		case "killall":
			return index == 0 ? Arrays.asList("mobs", "animals", "monsters", "players") : Collections.emptyList();
		case "time":
			return index == 0 ? Arrays.asList("day", "night", "0", "1000", "12000", "13000", "18000") : worldNames();
		case "weather":
			return index == 0 ? Arrays.asList("clear", "rain", "thunder") : worldNames();
		case "effect":
			if (index == 0) {
				List<String> effects = new ArrayList<>();
				for (PotionEffectType type : PotionEffectType.values())
					if (type != null)
						effects.add(type.getName().toLowerCase(Locale.ROOT));
				return effects;
			}
			return index == 3 ? online : Collections.emptyList();
		case "enchant":
			if (index == 0) {
				// TAB intentionally exposes every enchantment in the game, not only
				// those applicable to the item currently held.
				List<String> enchants = new ArrayList<>();
				for (Enchantment enchant : Enchantment.values())
					if (enchant != null)
						enchants.add(enchant.getName().toLowerCase(Locale.ROOT));
				addEnchantAliases(enchants, null);
				return enchants;
			}
			return index == 1 ? Arrays.asList("1", "2", "3", "4", "5", "10") : Collections.emptyList();
		case "repair":
			return index == 0 ? Arrays.asList("hand", "all") : Collections.emptyList();
		case "exp":
			return index == 0 ? Arrays.asList("add", "set") : index == 2 ? online : Collections.emptyList();
		case "tp":
		case "sudo":
			return index == 0 || (name.equals("tp") && index == 1) ? online : Collections.emptyList();
		case "day":
		case "night":
			return index == 0 ? worldNames() : Collections.emptyList();
		default:
			return Collections.emptyList();
		}
	}

	private List<String> worldNames() {
		List<String> names = new ArrayList<>();
		for (World world : Bukkit.getWorlds())
			names.add(world.getName());
		return names;
	}

	private void addEnchantAliases(List<String> values, ItemStack held) {
		values.addAll(Arrays.asList("protection", "fire_protection", "feather_falling", "blast_protection",
				"projectile_protection", "respiration", "aqua_affinity", "thorns", "depth_strider", "sharpness",
				"smite", "bane_of_arthropods", "knockback", "fire_aspect", "looting", "efficiency", "silk_touch",
				"unbreaking", "fortune", "power", "punch", "flame", "infinity", "luck_of_the_sea", "lure"));
	}

	private CommandResult itemstack(CommandSender s, Player p, String[] a) {
		if (!self(s, p, "itemstack") || a.length > 1)
			return a.length > 1 ? CommandResult.USAGE_ERROR : CommandResult.SUCCESS;
		ItemStack item = p.getItemInHand();
		if (item == null || item.getType() == Material.AIR) {
			send(s, "utilities.nothing-in-hand");
			return CommandResult.SUCCESS;
		}
		int amount = a.length == 0 ? 64 : Integer.parseInt(a[0]);
		if (amount < 1 || amount > 64) {
			send(s, "utilities.itemstack.invalid-amount");
			return CommandResult.SUCCESS;
		}
		item.setAmount(amount);
		p.setItemInHand(item);
		send(s, "utilities.itemstack.success");
		return CommandResult.SUCCESS;
	}

	private CommandResult itemrename(CommandSender s, Player p, String[] a) {
		if (!self(s, p, "itemrename"))
			return CommandResult.SUCCESS;
		if (a.length == 0)
			return CommandResult.USAGE_ERROR;
		ItemStack item = p.getItemInHand();
		if (item == null || item.getType() == Material.AIR) {
			send(s, "utilities.nothing-in-hand");
			return CommandResult.SUCCESS;
		}
		ItemMeta meta = item.getItemMeta();
		meta.setDisplayName(core.getService(TextFormatter.class).colorize(String.join(" ", a)));
		item.setItemMeta(meta);
		p.setItemInHand(item);
		send(s, "utilities.itemrename.renamed");
		return CommandResult.SUCCESS;
	}

	private CommandResult itemlore(CommandSender s, Player p, String[] a) {
		if (!self(s, p, "itemlore"))
			return CommandResult.SUCCESS;
		if (a.length == 0)
			return CommandResult.USAGE_ERROR;

		ItemStack item = p.getItemInHand();
		if (item == null || item.getType() == Material.AIR) {
			send(s, "utilities.nothing-in-hand");
			return CommandResult.SUCCESS;
		}

		String action;
		int textStart;
		if ("add".equalsIgnoreCase(a[0]) || "set".equalsIgnoreCase(a[0])
				|| "clear".equalsIgnoreCase(a[0])) {
			action = a[0].toLowerCase(Locale.ROOT);
			textStart = 1;
		} else {
			// Without an explicit action, treat the complete argument as an add line.
			action = "add";
			textStart = 0;
		}

		ItemMeta meta = item.getItemMeta();
		List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<String>();

		if ("clear".equals(action)) {
			if (a.length == 1) {
				if (meta.hasLore()) meta.setLore(null);
				item.setItemMeta(meta);
				p.setItemInHand(item);
				send(s, "utilities.itemlore.cleared");
				return CommandResult.SUCCESS;
			}
			if (a.length != 2) return CommandResult.USAGE_ERROR;
			final int lineNumber;
			try { lineNumber = Integer.parseInt(a[1]); }
			catch (NumberFormatException ex) { send(s, "utilities.itemlore.invalid-line-number"); return CommandResult.SUCCESS; }
			if (lineNumber < 1 || lineNumber > lore.size()) {
				send(s, "utilities.itemlore.line-not-found", "line", String.valueOf(lineNumber));
				return CommandResult.SUCCESS;
			}
			lore.remove(lineNumber - 1);
			meta.setLore(lore.isEmpty() ? null : lore);
			item.setItemMeta(meta); p.setItemInHand(item);
			send(s, "utilities.itemlore.line-cleared", "line", String.valueOf(lineNumber));
			return CommandResult.SUCCESS;
		}

		if ("set".equals(action)) {
			// Line numbers are one-based; only an existing line can be edited.
			if (a.length < 3)
				return CommandResult.USAGE_ERROR;

			final int lineNumber;
			try {
				lineNumber = Integer.parseInt(a[1]);
			} catch (NumberFormatException ex) {
				send(s, "utilities.itemlore.invalid-line-number");
				return CommandResult.SUCCESS;
			}

			if (lineNumber < 1 || lineNumber > lore.size()) {
				send(s, "utilities.itemlore.line-not-found", "line", String.valueOf(lineNumber));
				return CommandResult.SUCCESS;
			}

			String line = core.getService(TextFormatter.class).colorize(
					String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
			lore.set(lineNumber - 1, line);
			meta.setLore(lore);
			item.setItemMeta(meta);
			p.setItemInHand(item);
			send(s, "utilities.itemlore.line-updated", "line", String.valueOf(lineNumber));
			return CommandResult.SUCCESS;
		}

		if (a.length <= textStart)
			return CommandResult.USAGE_ERROR;

		String line = core.getService(TextFormatter.class).colorize(
				String.join(" ", Arrays.copyOfRange(a, textStart, a.length)));
		lore.add(line);
		meta.setLore(lore);
		item.setItemMeta(meta);
		p.setItemInHand(item);
		send(s, "utilities.itemlore.added");
		return CommandResult.SUCCESS;
	}

	private CommandResult enderchest(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		if (a.length == 0) {
			if (!self(s, p, "enderchest"))
				return CommandResult.SUCCESS;
			p.openInventory(p.getEnderChest());
			return CommandResult.SUCCESS;
		}
		if (!perm(s, "enderchest.others"))
			return CommandResult.NO_PERMISSION;
		Player t = online(s, a[0]);
		if (t == null)
			return CommandResult.SUCCESS;
		if (!s.hasPermission("gdib.command.enderchest.edit")) {
			// Read-only view is enforced by the inventory access listener.
			InventoryAccessListener.watch(s instanceof Player ? (Player) s : null, t.getEnderChest(), false);
		} else if (s instanceof Player)
			InventoryAccessListener.watch((Player) s, t.getEnderChest(), true);
		if (s instanceof Player)
			((Player) s).openInventory(t.getEnderChest());
		send(s, "utilities.enderchest.opened-other", "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult checkinv(CommandSender s, Player p, String[] a) {
		if (a.length != 1)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "checkinv"))
			return CommandResult.NO_PERMISSION;
		Player t = online(s, a[0]);
		if (t == null)
			return CommandResult.SUCCESS;
		if (p == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		if (p.getUniqueId().equals(t.getUniqueId())) {
			send(s, "utilities.checkinv.self");
			return CommandResult.SUCCESS;
		}
		boolean edit = s.hasPermission("gdib.command.checkinv.edit");
		String title = core.getService(me.gdib.core.common.config.CoreConfig.class).getConfiguration()
				.getString("utilities.checkinv.title", "&8Inspect: &e%player%").replace("%player%", t.getName());
		title = core.getService(TextFormatter.class).colorize(title);
		InventoryAccessListener.openInspect(p, t, edit, title);
		send(s, "utilities.checkinv.opened", "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult restore(CommandSender s, Player p, String[] a, boolean heal) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		Player t;
		if (a.length == 0) {
			if (!self(s, p, heal ? "heal" : "feed"))
				return CommandResult.SUCCESS;
			t = p;
		} else {
			if (!perm(s, (heal ? "heal" : "feed") + ".others"))
				return CommandResult.NO_PERMISSION;
			t = online(s, a[0]);
			if (t == null)
				return CommandResult.SUCCESS;
		}
		if (heal) {
			t.setHealth(t.getMaxHealth());
			t.setFoodLevel(20);
			t.setSaturation(20f);
			for (PotionEffect effect : new ArrayList<>(t.getActivePotionEffects()))
				t.removePotionEffect(effect.getType());
		} else {
			t.setFoodLevel(20);
			t.setSaturation(20f);
		}
		send(s, "utilities." + (heal ? "heal" : "feed") + (a.length == 0 ? ".self" : ".other"), "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult open(CommandSender s, Player p, String[] a, String kind) {
		if (a.length != 0)
			return CommandResult.USAGE_ERROR;
		if (!self(s, p, kind.equals("workbench") ? "workbench" : "anvil"))
			return CommandResult.SUCCESS;
		if (kind.equals("workbench"))
			p.openWorkbench(null, true);
		else
			p.openInventory(Bukkit.createInventory(null, InventoryType.ANVIL));
		return CommandResult.SUCCESS;
	}

	private CommandResult ping(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		Player t;
		if (a.length == 0) {
			if (!self(s, p, "ping"))
				return CommandResult.SUCCESS;
			t = p;
		} else {
			if (!perm(s, "ping.others"))
				return CommandResult.NO_PERMISSION;
			t = online(s, a[0]);
			if (t == null)
				return CommandResult.SUCCESS;
		}
		int ping = 0;
		try {
			Object handle = t.getClass().getMethod("getHandle").invoke(t);
			ping = handle.getClass().getField("ping").getInt(handle);
		} catch (Exception ignored) {
		}
		send(s, a.length == 0 ? "utilities.ping.self" : "utilities.ping.other", "player", t.getName(), "ping",
				String.valueOf(ping));
		return CommandResult.SUCCESS;
	}

	private CommandResult teleport(CommandSender s, Player p, String[] a) {
		if (a.length == 0 || a.length > 3)
			return CommandResult.USAGE_ERROR;
		if (a.length == 1) {
			if (!perm(s, "tp"))
				return CommandResult.NO_PERMISSION;
			if (p == null) {
				send(s, "general.player-only");
				return CommandResult.SUCCESS;
			}
			Player t = online(s, a[0]);
			if (t == null)
				return CommandResult.SUCCESS;
			if (!canTeleport(p) || !canTeleport(t))
				return CommandResult.SUCCESS;
			saveBack(p);
			p.teleport(t.getLocation());
			send(s, "utilities.tp.teleported", "target", t.getName());
			return CommandResult.SUCCESS;
		}
		if (a.length == 2) {
			if (!perm(s, "tp.others"))
				return CommandResult.NO_PERMISSION;
			Player source = online(s, a[0]), target = online(s, a[1]);
			if (source == null || target == null)
				return CommandResult.SUCCESS;
			if (!canTeleport(source) || !canTeleport(target))
				return CommandResult.SUCCESS;
			saveBack(source);
			source.teleport(target.getLocation());
			send(s, "utilities.tp.teleported-other", "player", source.getName(), "target", target.getName());
			return CommandResult.SUCCESS;
		}
		if (!perm(s, "tp.coordinates"))
			return CommandResult.NO_PERMISSION;
		if (p == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		double x = coord(a[0], p.getLocation().getX()), y = coord(a[1], p.getLocation().getY()),
				z = coord(a[2], p.getLocation().getZ());
		if (!canTeleport(p))
			return CommandResult.SUCCESS;
		saveBack(p);
		p.teleport(new Location(p.getWorld(), x, y, z, p.getLocation().getYaw(), p.getLocation().getPitch()));
		send(s, "utilities.tp.coordinates", "x", a[0], "y", a[1], "z", a[2]);
		return CommandResult.SUCCESS;
	}

	private CommandResult tphere(CommandSender s, Player p, String[] a) {
		if (a.length != 1)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "tphere"))
			return CommandResult.NO_PERMISSION;
		if (p == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		Player t = online(s, a[0]);
		if (t == null)
			return CommandResult.SUCCESS;
		if (!canTeleport(p) || !canTeleport(t))
			return CommandResult.SUCCESS;
		saveBack(t);
		t.teleport(p.getLocation());
		send(s, "utilities.tphere.success", "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult back(CommandSender s, Player p, String[] a) {
		if (a.length != 0)
			return CommandResult.USAGE_ERROR;
		if (!self(s, p, "back"))
			return CommandResult.SUCCESS;
		if (!canTeleport(p))
			return CommandResult.SUCCESS;
		Location loc = BACK.remove(p.getUniqueId());
		if (loc == null) {
			send(s, "utilities.back.none");
			return CommandResult.SUCCESS;
		}
		p.teleport(loc);
		send(s, "utilities.back.success");
		return CommandResult.SUCCESS;
	}

	private CommandResult repair(CommandSender s, Player p, String[] a) {
		if (!self(s, p, "repair"))
			return CommandResult.SUCCESS;
		if (a.length > 1 || (a.length == 1 && !a[0].equalsIgnoreCase("all") && !a[0].equalsIgnoreCase("hand")))
			return CommandResult.USAGE_ERROR;
		boolean all = a.length == 1 && a[0].equalsIgnoreCase("all");
		int count = 0;
		if (all) {
			PlayerInventory inv = p.getInventory();
			for (int i = 0; i < inv.getSize(); i++)
				if (repairItem(inv.getItem(i)))
					count++;
			for (ItemStack armor : inv.getArmorContents())
				if (repairItem(armor))
					count++;
			p.updateInventory();
			send(s, "utilities.repair.all", "count", String.valueOf(count));
		} else {
			if (repairItem(p.getItemInHand())) {
				p.updateInventory();
				send(s, "utilities.repair.hand");
			} else
				send(s, "utilities.repair.cannot");
		}
		return CommandResult.SUCCESS;
	}

	private boolean repairItem(ItemStack item) {
		if (item == null || item.getType() == Material.AIR || item.getType().getMaxDurability() <= 0)
			return false;
		if (item.getDurability() <= 0)
			return false;
		item.setDurability((short) 0);
		return true;
	}

	private CommandResult hat(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		Player target;
		if (!perm(s, "hat"))
			return CommandResult.NO_PERMISSION;
		if (a.length == 0) {
			if (p == null) {
				send(s, "general.player-only");
				return CommandResult.SUCCESS;
			}
			target = p;
		} else {
			if (!perm(s, "hat.others"))
				return CommandResult.NO_PERMISSION;
			target = online(s, a[0]);
			if (target == null)
				return CommandResult.SUCCESS;
		}
		if (p == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		ItemStack hand = p.getItemInHand();
		if (hand == null || hand.getType() == Material.AIR) {
			send(s, "utilities.nothing-in-hand");
			return CommandResult.SUCCESS;
		}
		ItemStack old = target.getInventory().getHelmet();
		target.getInventory().setHelmet(hand.clone());
		p.setItemInHand(new ItemStack(Material.AIR));
		if (old != null && old.getType() != Material.AIR) {
			HashMap<Integer, ItemStack> leftover = target.getInventory().addItem(old);
			for (ItemStack drop : leftover.values())
				target.getWorld().dropItemNaturally(target.getLocation(), drop);
		}
		target.updateInventory();
		p.updateInventory();
		send(s, a.length == 0 ? "utilities.hat.success" : "utilities.hat.success-other", "player", target.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult clearInventory(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		Player target;
		if (a.length == 0) {
			if (!self(s, p, "clearinventory"))
				return CommandResult.SUCCESS;
			target = p;
		} else {
			if (!perm(s, "clearinventory.others"))
				return CommandResult.NO_PERMISSION;
			target = online(s, a[0]);
			if (target == null)
				return CommandResult.SUCCESS;
		}
		String senderKey = s instanceof Player ? ((Player) s).getUniqueId().toString() : "console:" + s.getName();
		if (a.length == 1 && s instanceof Player) {
			long now = System.currentTimeMillis();
			PendingClear pending = CLEAR_CONFIRM.get(senderKey);
			if (pending != null && pending.expiresAt < now && pending.target.equals(target.getUniqueId())) {
				send(s, "general.confirmation-expired");
			}
			if (pending == null || pending.expiresAt < now || !pending.target.equals(target.getUniqueId())) {
				int timeout = core.getService(me.gdib.core.common.config.CoreConfig.class)
						.getConfirmationTimeoutSeconds();
				CLEAR_CONFIRM.put(senderKey, new PendingClear(target.getUniqueId(), now + timeout * 1000L));
				send(s, "general.confirmation-required", "seconds", String.valueOf(timeout), "action",
						"clear " + target.getName() + "'s inventory and armor");
				return CommandResult.SUCCESS;
			}
			CLEAR_CONFIRM.remove(senderKey);
		}
		target.getInventory().clear();
		target.getInventory().setArmorContents(null);
		target.updateInventory();
		send(s, a.length == 0 ? "utilities.clearinventory.self" : "utilities.clearinventory.other", "player",
				target.getName());
		if (a.length == 1)
			send(target, "utilities.clearinventory.target");
		return CommandResult.SUCCESS;
	}

	public static final class TrashHolder implements InventoryHolder {
		private Inventory inventory;

		@Override
		public Inventory getInventory() {
			return inventory;
		}
	}

	public static boolean isTrash(Inventory inventory) {
		return inventory != null && inventory.getHolder() instanceof TrashHolder;
	}

	public static void clearRuntimeState() {
		BACK.clear();
		CLEAR_CONFIRM.clear();
	}

	private CommandResult trash(Player p, String[] a) {
		if (a.length != 0)
			return CommandResult.USAGE_ERROR;
		if (!self(p, p, "trash"))
			return CommandResult.SUCCESS;
		TrashHolder holder = new TrashHolder();
		holder.inventory = Bukkit.createInventory(holder, 27, "Trash");
		p.openInventory(holder.inventory);
		return CommandResult.SUCCESS;
	}

	private CommandResult near(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		if (!self(s, p, "near"))
			return CommandResult.SUCCESS;
		int configured = core.getService(me.gdib.core.common.config.CoreConfig.class).getConfiguration()
				.getInt("utilities.near.radius", 100);
		int radius = a.length == 0 ? configured : Integer.parseInt(a[0]);
		if (radius < 1)
			return CommandResult.USAGE_ERROR;
		List<String> found = new ArrayList<>();
		for (Player t : p.getWorld().getPlayers()) {
			if (t == p || t.hasPermission("gdib.command.near.bypass"))
				continue;
			double d = p.getLocation().distance(t.getLocation());
			if (d <= radius)
				found.add(t.getName() + " (" + (int) d + "m)");
		}
		send(s, "utilities.near.result", "players", found.isEmpty() ? "None" : String.join(", ", found), "radius",
				String.valueOf(radius));
		return CommandResult.SUCCESS;
	}

	private CommandResult speed(CommandSender s, Player p, String[] a) {
		if (a.length < 1 || a.length > 3)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "speed"))
			return CommandResult.NO_PERMISSION;
		double requested = Double.parseDouble(a[0]);
		if (!Double.isFinite(requested) || requested <= 0)
			return CommandResult.USAGE_ERROR;
		boolean fly = false;
		Player target = p;
		if (a.length >= 2 && (a[1].equalsIgnoreCase("walk") || a[1].equalsIgnoreCase("fly")))
			fly = a[1].equalsIgnoreCase("fly");
		else if (a.length >= 2) {
			if (a.length != 2)
				return CommandResult.USAGE_ERROR;
			if (!perm(s, "speed.others"))
				return CommandResult.NO_PERMISSION;
			target = online(s, a[1]);
		}
		if (a.length == 3) {
			if (!perm(s, "speed.others"))
				return CommandResult.NO_PERMISSION;
			target = online(s, a[2]);
		}
		if (target == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		// Bukkit 1.8 restricts walk/fly speed to [-1, 1]; user values are scaled by
		// 0.1.
		float bukkitSpeed = (float) Math.min(1.0, requested / 10.0);
		if (fly) {
			if (!target.getAllowFlight()) {
				send(s, "utilities.speed.no-flight");
				return CommandResult.SUCCESS;
			}
			target.setFlySpeed(bukkitSpeed);
		} else
			target.setWalkSpeed(bukkitSpeed);
		send(s, "utilities.speed.success", "speed", a[0], "type", fly ? "fly" : "walk", "player", target.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult skull(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		if (!self(s, p, "skull"))
			return CommandResult.SUCCESS;
		String owner = a.length == 0 ? p.getName() : a[0];
		ItemStack head = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
		org.bukkit.inventory.meta.SkullMeta meta = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
		meta.setOwner(owner);
		head.setItemMeta(meta);
		HashMap<Integer, ItemStack> left = p.getInventory().addItem(head);
		for (ItemStack item : left.values())
			p.getWorld().dropItemNaturally(p.getLocation(), item);
		send(s, "utilities.skull.success", "player", owner);
		return CommandResult.SUCCESS;
	}

	private CommandResult helpop(CommandSender s, String[] a) {
		if (a.length == 0)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "helpop"))
			return CommandResult.NO_PERMISSION;
		String message = String.join(" ", a);
		if (s instanceof Player)
			message = core.getService(me.gdib.core.common.text.PlayerTextFormatService.class)
					.formatInput((Player) s, message, "gdib.helpop.color");
		for (Player staff : Bukkit.getOnlinePlayers())
			if (staff.hasPermission("gdib.command.helpop.receive"))
				staff.sendMessage(core.getService(MessageManager.class).get("utilities.helpop.format",
						values("player", s.getName(), "message", message)));
		send(s, "utilities.helpop.sent");
		return CommandResult.SUCCESS;
	}

	private CommandResult setTime(CommandSender s, Player p, String[] a, long time) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "time"))
			return CommandResult.NO_PERMISSION;
		World w = a.length == 1 ? Bukkit.getWorld(a[0]) : p == null ? null : p.getWorld();
		if (w == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		w.setTime(time);
		send(s, "utilities.time.changed", "time", time == 1000 ? "day" : "night");
		return CommandResult.SUCCESS;
	}

	private CommandResult time(CommandSender s, Player p, String[] a) {
		if (a.length < 1 || a.length > 2)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "time"))
			return CommandResult.NO_PERMISSION;
		World w = a.length == 2 ? Bukkit.getWorld(a[1]) : p == null ? null : p.getWorld();
		if (w == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		String v = a[0].toLowerCase(Locale.ROOT);
		w.setTime(v.equals("day") ? 1000L : v.equals("night") ? 13000L : Long.parseLong(v));
		send(s, "utilities.time.changed", "time", String.valueOf(w.getTime()));
		return CommandResult.SUCCESS;
	}

	private CommandResult broadcast(CommandSender s, String[] a) {
		if (a.length == 0)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "broadcast"))
			return CommandResult.NO_PERMISSION;
		String message = String.join(" ", a);
		if (s instanceof Player)
			message = core.getService(me.gdib.core.common.text.PlayerTextFormatService.class)
					.formatInput((Player) s, message, "gdib.broadcast.color");
		core.getService(MessageManager.class).broadcast(message);
		return CommandResult.SUCCESS;
	}

	private CommandResult kill(CommandSender s, String[] a) {
		if (a.length != 1)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "kill"))
			return CommandResult.NO_PERMISSION;
		Player t = online(s, a[0]);
		if (t != null) {
			t.setHealth(0);
			send(s, "utilities.kill.success", "player", t.getName());
		}
		return CommandResult.SUCCESS;
	}

	private CommandResult killall(CommandSender s, String[] a) {
		if (a.length != 1)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "killall"))
			return CommandResult.NO_PERMISSION;
		String type = a[0].toLowerCase(Locale.ROOT);
		if (!Arrays.asList("mobs", "animals", "monsters", "players").contains(type))
			return CommandResult.USAGE_ERROR;
		if (type.equals("players") && !s.hasPermission("gdib.command.killall.players"))
			return CommandResult.NO_PERMISSION;
		int killed = 0;
		for (World w : Bukkit.getWorlds())
			for (Entity e : new ArrayList<>(w.getEntities())) {
				boolean match = false;
				if (type.equals("players"))
					match = e instanceof Player;
				else if (type.equals("animals"))
					match = e instanceof Animals;
				else if (type.equals("monsters"))
					match = e instanceof Monster;
				else if (type.equals("mobs"))
					match = e instanceof Creature;
				if (match && !(e instanceof Player && !s.hasPermission("gdib.command.killall.players"))) {
					e.remove();
					killed++;
				}
			}
		send(s, "utilities.killall.success", "count", String.valueOf(killed), "type", type);
		return CommandResult.SUCCESS;
	}

	private CommandResult god(CommandSender s, Player p, String[] a) {
		if (a.length > 1)
			return CommandResult.USAGE_ERROR;
		if (a.length == 1) {
			if (!perm(s, "god.others"))
				return CommandResult.NO_PERMISSION;
			p = online(s, a[0]);
			if (p == null)
				return CommandResult.SUCCESS;
		} else if (!self(s, p, "god"))
			return CommandResult.SUCCESS;
		GodState.toggle(p);
		boolean enabled = GodState.isGod(p);
		String state = enabled ? "enabled" : "disabled";
		send(p, "utilities.god." + state);
		if (a.length == 1)
			send(s, "utilities.god." + state + "-other", "player", p.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult effect(CommandSender s, Player p, String[] a) {
		if (a.length < 2 || a.length > 4)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "effect"))
			return CommandResult.NO_PERMISSION;
		if (a.length == 4 && !perm(s, "effect.others"))
			return CommandResult.NO_PERMISSION;
		Player t = a.length == 4 ? online(s, a[3]) : p;
		if (t == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		PotionEffectType type = PotionEffectType.getByName(a[0].toUpperCase(Locale.ROOT));
		if (type == null) {
			send(s, "utilities.effect.invalid");
			return CommandResult.SUCCESS;
		}
		int seconds = Integer.parseInt(a[1]), level = a.length >= 3 ? Integer.parseInt(a[2]) : 1;
		if (seconds < 1 || level < 1)
			return CommandResult.USAGE_ERROR;
		t.addPotionEffect(new PotionEffect(type, seconds * 20, level - 1), true);
		send(s, "utilities.effect.success", "effect", type.getName(), "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult weather(CommandSender s, Player p, String[] a) {
		if (a.length < 1 || a.length > 2)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "weather"))
			return CommandResult.NO_PERMISSION;
		World w = a.length == 2 ? Bukkit.getWorld(a[1]) : p == null ? null : p.getWorld();
		if (w == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		switch (a[0].toLowerCase(Locale.ROOT)) {
		case "sun":
		case "clear":
			w.setStorm(false);
			w.setThundering(false);
			break;
		case "rain":
			w.setStorm(true);
			w.setThundering(false);
			break;
		case "thunder":
			w.setStorm(true);
			w.setThundering(true);
			break;
		default:
			return CommandResult.USAGE_ERROR;
		}
		send(s, "utilities.weather.success", "weather", a[0]);
		return CommandResult.SUCCESS;
	}

	private CommandResult top(CommandSender s, Player p, String[] a) {
		if (a.length != 0)
			return CommandResult.USAGE_ERROR;
		if (!self(s, p, "top"))
			return CommandResult.SUCCESS;
		if (!canTeleport(p))
			return CommandResult.SUCCESS;
		Location l = p.getLocation();
		int y = p.getWorld().getHighestBlockYAt(l.getBlockX(), l.getBlockZ());
		while (y < p.getWorld().getMaxHeight() - 2
				&& (!p.getWorld().getBlockAt(l.getBlockX(), y + 1, l.getBlockZ()).isEmpty()
						|| !p.getWorld().getBlockAt(l.getBlockX(), y + 2, l.getBlockZ()).isEmpty()))
			y++;
		saveBack(p);
		p.teleport(
				new Location(p.getWorld(), l.getBlockX() + 0.5, y + 1, l.getBlockZ() + 0.5, l.getYaw(), l.getPitch()));
		return CommandResult.SUCCESS;
	}

	private CommandResult exp(CommandSender s, Player p, String[] a) {
		if (a.length < 2 || a.length > 3)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "exp"))
			return CommandResult.NO_PERMISSION;
		if (a.length == 3 && !perm(s, "exp.others"))
			return CommandResult.NO_PERMISSION;
		Player t = a.length == 3 ? online(s, a[2]) : p;
		if (t == null) {
			send(s, "general.player-only");
			return CommandResult.SUCCESS;
		}
		String action = a[0].toLowerCase(Locale.ROOT);
		int amount = Integer.parseInt(a[1]);
		if (action.equals("add"))
			t.giveExp(amount);
		else if (action.equals("set")) {
			t.setTotalExperience(0);
			t.setLevel(0);
			t.setExp(0);
			t.giveExp(amount);
		} else
			return CommandResult.USAGE_ERROR;
		send(s, "utilities.exp.success", "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult sudo(CommandSender s, String[] a) {
		if (a.length < 2)
			return CommandResult.USAGE_ERROR;
		if (!perm(s, "sudo"))
			return CommandResult.NO_PERMISSION;
		Player t = online(s, a[0]);
		if (t == null)
			return CommandResult.SUCCESS;
		String action = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
		if (action.startsWith("/"))
			Bukkit.dispatchCommand(t, action.substring(1));
		else
			t.chat(action);
		send(s, "utilities.sudo.success", "player", t.getName());
		return CommandResult.SUCCESS;
	}

	private CommandResult enchant(CommandSender s, Player p, String[] a) {
		if (a.length > 2)
			return CommandResult.USAGE_ERROR;
		if (!self(s, p, "enchant"))
			return CommandResult.SUCCESS;
		ItemStack item = p.getItemInHand();
		if (item == null || item.getType() == Material.AIR) {
			send(s, "utilities.nothing-in-hand");
			return CommandResult.SUCCESS;
		}

		if (a.length == 0) {
			List<String> available = new ArrayList<>();
			for (Enchantment enchant : Enchantment.values()) {
				if (enchant != null)
					available.add(enchantDisplayName(enchant));
			}
			if (available.isEmpty())
				send(s, "utilities.enchant.none-available");
			else
				send(s, "utilities.enchant.available", "enchants", String.join(", ", available));
			return CommandResult.SUCCESS;
		}

		String key = a[0].toUpperCase(Locale.ROOT).replace('-', '_');
		if (key.equals("POWER"))
			key = "ARROW_DAMAGE";
		else if (key.equals("PUNCH"))
			key = "ARROW_KNOCKBACK";
		else if (key.equals("FLAME"))
			key = "ARROW_FIRE";
		else if (key.equals("INFINITY"))
			key = "ARROW_INFINITE";
		else if (key.equals("PROTECTION"))
			key = "PROTECTION_ENVIRONMENTAL";
		else if (key.equals("FIRE_PROTECTION"))
			key = "PROTECTION_FIRE";
		else if (key.equals("FEATHER_FALLING"))
			key = "PROTECTION_FALL";
		else if (key.equals("BLAST_PROTECTION"))
			key = "PROTECTION_EXPLOSIONS";
		else if (key.equals("PROJECTILE_PROTECTION"))
			key = "PROTECTION_PROJECTILE";
		else if (key.equals("RESPIRATION"))
			key = "OXYGEN";
		else if (key.equals("AQUA_AFFINITY"))
			key = "WATER_WORKER";
		else if (key.equals("SHARPNESS"))
			key = "DAMAGE_ALL";
		else if (key.equals("SMITE"))
			key = "DAMAGE_UNDEAD";
		else if (key.equals("BANE_OF_ARTHROPODS"))
			key = "DAMAGE_ARTHROPODS";
		else if (key.equals("UNBREAKING"))
			key = "DURABILITY";
		else if (key.equals("EFFICIENCY"))
			key = "DIG_SPEED";
		else if (key.equals("SILK_TOUCH"))
			key = "SILK_TOUCH";
		else if (key.equals("FORTUNE"))
			key = "LOOT_BONUS_BLOCKS";
		else if (key.equals("LOOTING"))
			key = "LOOT_BONUS_MOBS";
		else if (key.equals("FIRE_ASPECT"))
			key = "FIRE_ASPECT";
		else if (key.equals("DEPTH_STRIDER"))
			key = "DEPTH_STRIDER";
		else if (key.equals("LUCK_OF_THE_SEA"))
			key = "LUCK";
		else if (key.equals("LURE"))
			key = "LURE";

		Enchantment enchant;
		try {
			enchant = Enchantment.getByName(key);
		} catch (Exception ignored) {
			enchant = null;
		}
		if (enchant == null) {
			send(s, "utilities.enchant.invalid");
			return CommandResult.SUCCESS;
		}
		int level = a.length == 2 ? Integer.parseInt(a[1]) : 1;
		if (level < 0 || level > 127)
			return CommandResult.USAGE_ERROR;
		if (level == 0) {
			if (!item.getEnchantments().containsKey(enchant)) {
				send(s, "utilities.enchant.not-applied", "enchantment", enchantDisplayName(enchant));
				return CommandResult.SUCCESS;
			}
			item.removeEnchantment(enchant);
			p.setItemInHand(item);
			p.updateInventory();
			send(s, "utilities.enchant.removed", "enchantment", enchantDisplayName(enchant));
			return CommandResult.SUCCESS;
		}
		// Unsafe enchantments intentionally allow any registered enchantment on any item.
		item.addUnsafeEnchantment(enchant, level);
		p.setItemInHand(item);
		p.updateInventory();
		send(s, "utilities.enchant.success", "enchantment", enchantDisplayName(enchant), "level",
				String.valueOf(level));
		return CommandResult.SUCCESS;
	}

	private String enchantDisplayName(Enchantment enchant) {
		String name = enchant.getName().toLowerCase(Locale.ROOT);
		switch (name) {
		case "arrow_damage":
			return "power";
		case "arrow_knockback":
			return "punch";
		case "arrow_fire":
			return "flame";
		case "arrow_infinite":
			return "infinity";
		case "protection_environmental":
			return "protection";
		case "protection_fire":
			return "fire_protection";
		case "protection_fall":
			return "feather_falling";
		case "protection_explosions":
			return "blast_protection";
		case "protection_projectile":
			return "projectile_protection";
		case "oxygen":
			return "respiration";
		case "water_worker":
			return "aqua_affinity";
		case "damage_all":
			return "sharpness";
		case "damage_undead":
			return "smite";
		case "damage_arthropods":
			return "bane_of_arthropods";
		case "durability":
			return "unbreaking";
		case "dig_speed":
			return "efficiency";
		case "loot_bonus_blocks":
			return "fortune";
		case "loot_bonus_mobs":
			return "looting";
		case "luck":
			return "luck_of_the_sea";
		default:
			return name;
		}
	}

	private boolean self(CommandSender s, Player p, String command) {
		if (p == null) {
			send(s, "general.player-only");
			return false;
		}
		if (!s.hasPermission("gdib.command." + command)) {
			send(s, "general.no-permission");
			return false;
		}
		return true;
	}

	private boolean perm(CommandSender s, String suffix) {
		return s.hasPermission("gdib.command." + suffix);
	}

	private Player online(CommandSender s, String name) {
		Player p = Bukkit.getPlayerExact(name);
		if (p == null)
			send(s, "general.player-not-found", "player", name);
		return p;
	}

	public static void recordBackLocation(Player p) {
		if (p != null)
			BACK.put(p.getUniqueId(), p.getLocation().clone());
	}

	private void saveBack(Player p) {
		recordBackLocation(p);
	}

	private boolean canTeleport(Player player) {
		me.gdib.core.modules.combat.api.CombatService combat = core
				.getOptionalService(me.gdib.core.modules.combat.api.CombatService.class).orElse(null);
		if (combat != null && combat.isInCombat(player) && !player.hasPermission("gdib.combat.bypass.commands")) {
			send(player, "combat.command-blocked");
			return false;
		}
		return true;
	}

	private double coord(String value, double current) {
		return value.startsWith("~")
				? (value.length() == 1 ? current : current + Double.parseDouble(value.substring(1)))
				: Double.parseDouble(value);
	}

	private void send(CommandSender s, String path) {
		s.sendMessage(core.getService(MessageManager.class).get(path));
	}

	private void send(CommandSender s, String path, String... pairs) {
		s.sendMessage(core.getService(MessageManager.class).get(path, values(pairs)));
	}

	private Map<String, String> values(String... pairs) {
		Map<String, String> m = new HashMap<>();
		for (int i = 0; i + 1 < pairs.length; i += 2)
			m.put(pairs[i], pairs[i + 1]);
		return m;
	}

	private static final class PendingClear {
		private final UUID target;
		private final long expiresAt;

		private PendingClear(UUID target, long expiresAt) {
			this.target = target;
			this.expiresAt = expiresAt;
		}
	}

	private String usage(String cmd) {
		switch (cmd) {
		case "itemstack":
			return "§cUsage: /itemstack [amount]";
		case "itemrename":
			return "§cUsage: /itemrename <name>";
		case "itemlore":
			return "§cUsage: /itemlore [add] <text> | /itemlore set <line> <text> | /itemlore clear [line]";
		case "enderchest":
			return "§cUsage: /enderchest [player]";
		case "checkinv":
			return "§cUsage: /checkinv <player>";
		case "feed":
		case "heal":
			return "§cUsage: /" + cmd + " [player]";
		case "workbench":
		case "anvil":
		case "back":
		case "trash":
		case "top":
			return "§cUsage: /" + cmd;
		case "ping":
		case "skull":
		case "hat":
			return "§cUsage: /" + cmd + " [player]";
		case "tp":
			return "§cUsage: /tp <player> | /tp <player> <target> | /tp <x> <y> <z>";
		case "tphere":
			return "§cUsage: /tphere <player>";
		case "repair":
			return "§cUsage: /repair [hand|all]";
		case "clearinventory":
			return "§cUsage: /clearinventory [player]";
		case "near":
			return "§cUsage: /near [radius]";
		case "speed":
			return "§cUsage: /speed <value> [walk|fly] [player]";
		case "helpop":
			return "§cUsage: /helpop <message>";
		case "day":
		case "night":
			return "§cUsage: /" + cmd + " [world]";
		case "time":
			return "§cUsage: /time <day|night|ticks> [world]";
		case "broadcast":
			return "§cUsage: /broadcast <message>";
		case "kill":
			return "§cUsage: /kill <player>";
		case "killall":
			return "§cUsage: /killall <mobs|animals|monsters|players>";
		case "god":
			return "§cUsage: /god [player]";
		case "effect":
			return "§cUsage: /effect <effect> <seconds> [level] [player]";
		case "weather":
			return "§cUsage: /weather <clear|rain|thunder> [world]";
		case "exp":
			return "§cUsage: /exp <add|set> <amount> [player]";
		case "sudo":
			return "§cUsage: /sudo <player> <command|message>";
		case "enchant":
			return "§cUsage: /enchant <enchantment> [level]";
		default:
			return "§cUsage: /" + cmd;
		}
	}
}
