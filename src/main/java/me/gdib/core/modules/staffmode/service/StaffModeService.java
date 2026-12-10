package me.gdib.core.modules.staffmode.service;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import me.gdib.core.kernel.ModuleContext;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import me.gdib.core.modules.scoreboard.context.ScoreboardContext;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;

/**
 * Owns temporary StaffMode sessions and restores the player's original state.
 * Original snapshots are persisted for the full StaffMode session so an
 * unexpected disconnect, death or process crash cannot lose the player's
 * inventory, armor, effects or game state.
 */
public final class StaffModeService {
	private final Map<UUID, Session> sessions = new HashMap<>();
	private final Map<UUID, Session> pendingQuitRestores = new HashMap<>();
	private final Set<UUID> pendingJoinRestores = new HashSet<>();
	private final ScoreboardContextService scoreboards;
	private final StaffItemManager items;
	private final StaffVanishService vanish;
	private final ModuleContext context;
	private final File restoreFile;
	private final YamlConfiguration restoreData;

	public StaffModeService(ModuleContext context, ScoreboardContextService scoreboards, StaffItemManager items,
			StaffVanishService vanish) {
		this.context = Objects.requireNonNull(context, "ModuleContext cannot be null");
		this.scoreboards = scoreboards;
		this.items = items;
		this.vanish = vanish;
		this.restoreFile = new File(context.getPlugin().getDataFolder(), "data/staffmode-restore.yml");
		this.restoreData = YamlConfiguration.loadConfiguration(restoreFile);
	}

	public boolean isInStaffMode(Player player) {
		return player != null && sessions.containsKey(player.getUniqueId());
	}

	public boolean isInStaffMode(UUID id) {
		return id != null && sessions.containsKey(id);
	}

	public boolean enable(Player player) {
		if (player == null || !player.isOnline() || isInStaffMode(player))
			return false;
		UUID id = player.getUniqueId();
		Session session = new Session(player, vanish.isVanished(player));
		pendingQuitRestores.remove(id);
		removePersisted(id);

		// Persist the original snapshot immediately. This protects the player if
		// the process stops unexpectedly while StaffMode is active.
		if (!persist(id, session)) {
			return false;
		}
		sessions.put(id, session);

		// StaffMode starts with a clean creative inventory and no inherited effects.
		player.setGameMode(GameMode.CREATIVE);
		player.getInventory().clear();
		player.getInventory().setArmorContents(new ItemStack[4]);
		for (PotionEffect effect : player.getActivePotionEffects()) {
			player.removePotionEffect(effect.getType());
		}

		vanish.setVanished(player, true, false);
		items.give(player, vanish.isVanished(player));
		if (scoreboards != null)
			scoreboards.activate(player, ScoreboardContext.STAFF_MODE);
		player.updateInventory();
		return true;
	}

	public boolean disable(Player player) {
		if (player == null || !isInStaffMode(player))
			return false;
		UUID id = player.getUniqueId();
		Session session = sessions.remove(id);
		if (!session.wasVanished)
			vanish.setVanished(player, false, false);
		items.removeStaffItems(player);
		session.restore(player);
		removePersisted(id);
		if (scoreboards != null) {
			scoreboards.deactivate(player, ScoreboardContext.STAFF_MODE);
			scheduleScoreboardRefresh(player);
		}
		player.updateInventory();
		return true;
	}

	public boolean wasVanishedBefore(Player player) {
		Session session = player == null ? null : sessions.get(player.getUniqueId());
		return session != null && session.wasVanished;
	}

	public Set<UUID> getActivePlayers() {
		return Collections.unmodifiableSet(new HashSet<>(sessions.keySet()));
	}

	public void restoreAll() {
		for (UUID id : new ArrayList<>(pendingQuitRestores.keySet())) {
			Player player = Bukkit.getPlayer(id);
			Session session = pendingQuitRestores.remove(id);
			if (player != null && player.isOnline()) {
				restoreSession(player, session);
				removePersisted(id);
			}
			// If the player is offline, keep the persisted snapshot for their next join.
		}
		for (UUID id : new ArrayList<>(sessions.keySet())) {
			Player player = Bukkit.getPlayer(id);
			Session session = sessions.remove(id);
			if (player != null && player.isOnline()) {
				restoreSession(player, session);
				removePersisted(id);
			}
			// An offline session must remain recoverable from staffmode-restore.yml.
		}
	}

	/**
	 * Ends StaffMode when its player dies. The temporary StaffMode inventory is
	 * never dropped; the original snapshot is persisted and restored after respawn.
	 */
	public boolean handleDeath(Player player) {
		if (player == null)
			return false;
		UUID id = player.getUniqueId();
		Session session = sessions.remove(id);
		if (session == null)
			return false;

		pendingQuitRestores.put(id, session);
		persist(id, session);

		if (!session.wasVanished && vanish != null)
			vanish.setVanished(player, false, false);
		items.removeStaffItems(player);
		player.getInventory().clear();
		player.getInventory().setArmorContents(new ItemStack[4]);
		player.setItemOnCursor(null);

		if (scoreboards != null) {
			scoreboards.deactivate(player, ScoreboardContext.STAFF_MODE);
			scheduleScoreboardRefresh(player);
		}
		player.updateInventory();
		return true;
	}

	/**
	 * Restores a death-ended StaffMode session after Bukkit has respawned the
	 * player.
	 */
	public void handleRespawn(final Player player) {
		if (player == null)
			return;
		final UUID id = player.getUniqueId();
		context.runSync(new Runnable() {
			@Override
			public void run() {
				if (!player.isOnline())
					return;
				Session session = pendingQuitRestores.remove(id);
				if (session == null)
					session = loadPersisted(id);
				if (session == null)
					return;
				restoreSession(player, session);
				removePersisted(id);
				if (vanish != null)
					vanish.refreshVisibility(player);
			}
		});
	}

	public void handleQuit(Player player) {
		if (player == null)
			return;
		UUID id = player.getUniqueId();
		Session session = sessions.remove(id);
		if (session == null)
			return;

		// Persist before the server's player-data save can capture the temporary
		// creative state/inventory. Join restoration is therefore independent of
		// PlayerQuitEvent ordering and survives a plugin/server restart.
		pendingQuitRestores.put(id, session);
		persist(id, session);
		restoreSession(player, session);
	}

	public void handleJoin(final Player player) {
		if (player == null || !player.isOnline())
			return;
		final UUID id = player.getUniqueId();
		if (!pendingJoinRestores.add(id))
			return;

		// Run after all join listeners have completed. Some server forks/plugins
		// still touch the joining player's inventory during PlayerJoinEvent.
		context.runSync(new Runnable() {
			@Override
			public void run() {
				pendingJoinRestores.remove(id);
				if (!player.isOnline())
					return;

				Session session = pendingQuitRestores.remove(id);
				if (session == null)
					session = loadPersisted(id);
				if (session == null)
					return;

				restoreSession(player, session);
				removePersisted(id);
				if (vanish != null)
					vanish.refreshVisibility(player);
			}
		});
	}

	private void restoreSession(Player player, Session session) {
		if (session == null)
			return;
		if (!session.wasVanished)
			vanish.setVanished(player, false, false);
		items.removeStaffItems(player);
		session.restore(player);
		if (scoreboards != null) {
			scoreboards.deactivate(player, ScoreboardContext.STAFF_MODE);
			scheduleScoreboardRefresh(player);
		}
		player.updateInventory();
	}

	private void scheduleScoreboardRefresh(final Player player) {
		context.runSync(new Runnable() {
			@Override
			public void run() {
				if (player.isOnline() && scoreboards != null)
					scoreboards.refresh(player);
			}
		});
	}

	private boolean persist(UUID id, Session session) {
		String base = "players." + id.toString();
		restoreData.set(base, null);
		restoreData.set(base + ".contents-size", session.contents.length);
		for (int i = 0; i < session.contents.length; i++) {
			if (session.contents[i] != null)
				restoreData.set(base + ".contents." + i, session.contents[i]);
		}
		for (int i = 0; i < session.armor.length; i++) {
			if (session.armor[i] != null)
				restoreData.set(base + ".armor." + i, session.armor[i]);
		}
		restoreData.set(base + ".held-slot", session.heldSlot);
		restoreData.set(base + ".level", session.level);
		restoreData.set(base + ".exp", session.exp);
		restoreData.set(base + ".game-mode", session.gameMode.name());
		restoreData.set(base + ".allow-flight", session.allowFlight);
		restoreData.set(base + ".flying", session.flying);
		restoreData.set(base + ".walk-speed", session.walkSpeed);
		restoreData.set(base + ".fly-speed", session.flySpeed);
		restoreData.set(base + ".was-vanished", session.wasVanished);
		restoreData.set(base + ".effects", null);
		for (int i = 0; i < session.effects.size(); i++) {
			PotionEffect effect = session.effects.get(i);
			String path = base + ".effects." + i;
			restoreData.set(path + ".type", effect.getType().getName());
			restoreData.set(path + ".duration", effect.getDuration());
			restoreData.set(path + ".amplifier", effect.getAmplifier());
			restoreData.set(path + ".ambient", effect.isAmbient());
		}
		return saveRestoreData();
	}

	private Session loadPersisted(UUID id) {
		String base = "players." + id.toString();
		if (!restoreData.contains(base))
			return null;
		int size = restoreData.getInt(base + ".contents-size", 36);
		ItemStack[] contents = new ItemStack[size];
		for (int i = 0; i < size; i++) {
			ItemStack item = restoreData.getItemStack(base + ".contents." + i);
			contents[i] = item == null ? null : item.clone();
		}
		ItemStack[] armor = new ItemStack[4];
		for (int i = 0; i < 4; i++) {
			ItemStack item = restoreData.getItemStack(base + ".armor." + i);
			armor[i] = item == null ? null : item.clone();
		}
		List<PotionEffect> effects = new ArrayList<>();
		if (restoreData.isConfigurationSection(base + ".effects")) {
			for (String key : restoreData.getConfigurationSection(base + ".effects").getKeys(false)) {
				String path = base + ".effects." + key;
				PotionEffectType type = PotionEffectType.getByName(restoreData.getString(path + ".type", ""));
				if (type != null)
					effects.add(new PotionEffect(type, restoreData.getInt(path + ".duration", 0),
							restoreData.getInt(path + ".amplifier", 0),
							restoreData.getBoolean(path + ".ambient", false)));
			}
		}
		GameMode mode;
		try {
			mode = GameMode.valueOf(restoreData.getString(base + ".game-mode", "SURVIVAL"));
		} catch (IllegalArgumentException ex) {
			mode = GameMode.SURVIVAL;
		}
		return new Session(contents, armor, restoreData.getInt(base + ".held-slot", 0),
				restoreData.getInt(base + ".level", 0), (float) restoreData.getDouble(base + ".exp", 0.0), mode,
				restoreData.getBoolean(base + ".allow-flight", false), restoreData.getBoolean(base + ".flying", false),
				(float) restoreData.getDouble(base + ".walk-speed", 0.2),
				(float) restoreData.getDouble(base + ".fly-speed", 0.1),
				restoreData.getBoolean(base + ".was-vanished", false), effects);
	}

	private void removePersisted(UUID id) {
		String base = "players." + id.toString();
		if (!restoreData.contains(base)) {
			return;
		}
		restoreData.set(base, null);
		org.bukkit.configuration.ConfigurationSection players = restoreData.getConfigurationSection("players");
		if (players == null || players.getKeys(false).isEmpty()) {
			restoreData.set("players", null);
			if (restoreFile.exists() && !restoreFile.delete()) {
				// Keep an empty, valid recovery file if the filesystem refuses deletion.
				saveRestoreData();
			}
			return;
		}
		saveRestoreData();
	}

	private boolean saveRestoreData() {
		try {
			File parent = restoreFile.getParentFile();
			if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
				throw new IOException("Could not create directory " + parent.getAbsolutePath());
			}
			restoreData.save(restoreFile);
			return true;
		} catch (IOException ex) {
			context.getPlugin().getLogger().severe("Could not save StaffMode recovery data: " + ex.getMessage());
			return false;
		}
	}

	private static final class Session {
		final ItemStack[] contents, armor;
		final int heldSlot, level;
		final float exp, walkSpeed, flySpeed;
		final GameMode gameMode;
		final boolean allowFlight, flying, wasVanished;
		final List<PotionEffect> effects;

		Session(Player p, boolean wasVanished) {
			this(cloneItems(p.getInventory().getContents()), cloneItems(p.getInventory().getArmorContents()),
					p.getInventory().getHeldItemSlot(), p.getLevel(), p.getExp(), p.getGameMode(), p.getAllowFlight(),
					p.isFlying(), p.getWalkSpeed(), p.getFlySpeed(), wasVanished,
					new ArrayList<PotionEffect>(p.getActivePotionEffects()));
		}

		Session(ItemStack[] contents, ItemStack[] armor, int heldSlot, int level, float exp, GameMode gameMode,
				boolean allowFlight, boolean flying, float walkSpeed, float flySpeed, boolean wasVanished,
				List<PotionEffect> effects) {
			this.contents = cloneItems(contents);
			this.armor = cloneItems(armor);
			this.heldSlot = heldSlot;
			this.level = level;
			this.exp = exp;
			this.gameMode = gameMode;
			this.allowFlight = allowFlight;
			this.flying = flying;
			this.walkSpeed = walkSpeed;
			this.flySpeed = flySpeed;
			this.wasVanished = wasVanished;
			this.effects = new ArrayList<PotionEffect>(effects);
		}

		void restore(Player p) {
			p.getInventory().setContents(cloneItems(contents));
			p.getInventory().setArmorContents(cloneItems(armor));
			p.getInventory().setHeldItemSlot(Math.max(0, Math.min(8, heldSlot)));
			p.setLevel(level);
			p.setExp(exp);
			p.setGameMode(gameMode);
			p.setWalkSpeed(walkSpeed);
			p.setFlySpeed(flySpeed);
			p.setAllowFlight(allowFlight);
			p.setFlying(allowFlight && flying);
			for (PotionEffect active : p.getActivePotionEffects())
				p.removePotionEffect(active.getType());
			for (PotionEffect effect : effects)
				p.addPotionEffect(effect, true);
		}

		private static ItemStack[] cloneItems(ItemStack[] source) {
			ItemStack[] copy = new ItemStack[source.length];
			for (int i = 0; i < source.length; i++)
				copy[i] = source[i] == null ? null : source[i].clone();
			return copy;
		}
	}
}
