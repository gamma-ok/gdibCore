package me.gdib.core.modules.combat.log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.config.CombatConfig;

/** Coordinates the complete lifecycle of persistent combat-log sessions. */
final class CombatLogSessionManager {
	private final Plugin plugin;
	private final ModuleContext context;
	private final CombatService combat;
	private final CombatConfig config;
	private final MessageManager messages;
	private final Map<UUID, CombatLogRecord> pending = new HashMap<>();
	private final CombatLogStorage storage;
	private final CombatLogLoggerManager loggerManager;
	private final CombatLogInventoryManager inventoryManager;
	private final CombatLogVitalsManager vitalsManager;

	CombatLogSessionManager(ModuleContext context, Plugin plugin, CombatService combat, CombatConfig config, MessageManager messages) {
		if (plugin == null || combat == null || config == null || messages == null)
			throw new IllegalArgumentException("CombatLog dependencies are required");
		this.context = java.util.Objects.requireNonNull(context, "ModuleContext cannot be null");
		this.plugin = plugin;
		this.combat = combat;
		this.config = config;
		this.messages = messages;
		this.storage = new CombatLogStorage(plugin);
		this.loggerManager = new CombatLogLoggerManager(context, pending);
		this.inventoryManager = new CombatLogInventoryManager(context, plugin, this::savePending);
		this.vitalsManager = new CombatLogVitalsManager(plugin);
		loadPending();
		this.loggerManager.startMonitoring(this::monitorLoggers);
	}

	void handleQuit(PlayerQuitEvent event) {
		Player player = event.getPlayer();
		UUID playerId = player.getUniqueId();
		if (!combat.isInCombat(playerId))
			return;

		plugin.getLogger().info("CombatLog: detected combat logout for " + player.getName() + " (kill-on-quit="
				+ config.isKillOnQuitEnabled() + ").");
		if (config.isKillOnQuitEnabled()) {
			broadcast("combat.instant-death", player.getName(), player.getLocation());
			applyInstantLogoutDeath(player);
		} else {
			createLogger(player);
		}
	}

	private void applyInstantLogoutDeath(Player player) {
		double healthBefore = player.getHealth();
		try {
			if (healthBefore > 0.0D && !player.isDead())
				player.damage(Math.max(healthBefore + 1.0D, 100.0D));
		} catch (RuntimeException exception) {
			plugin.getLogger().log(Level.WARNING,
					"CombatLog: normal lethal damage failed for " + player.getName() + "; using health fallback.",
					exception);
		}
		if (!player.isDead() && player.getHealth() > 0.0D) {
			try {
				player.setHealth(0.0D);
			} catch (RuntimeException exception) {
				plugin.getLogger().log(Level.SEVERE,
						"CombatLog: could not force logout death for " + player.getName() + ".", exception);
			}
		}
		plugin.getLogger().info("CombatLog: logout punishment processed for " + player.getName() + " (health "
				+ healthBefore + " -> " + player.getHealth() + ", dead=" + player.isDead() + ").");
	}

	private void createLogger(Player player) {
		UUID playerId = player.getUniqueId();
		removeExisting(playerId, false);
		Location location = player.getLocation().clone();
		// Snapshot every inventory component immediately while PlayerQuitEvent is
		// still being handled. Never read the player's inventory from a delayed task.
		ItemStack[] contents = cloneItems(player.getInventory().getContents());
		ItemStack[] armor = cloneItems(player.getInventory().getArmorContents());
		int heldSlot = player.getInventory().getHeldItemSlot();
		CombatLogVitalsManager.Snapshot vitals = vitalsManager.capture(player);
		double savedCombatDuration = combat.getDurationSeconds(playerId);
		if (savedCombatDuration <= 0.0D)
			savedCombatDuration = 30.0D;
		Zombie zombie = (Zombie) location.getWorld().spawnEntity(location, EntityType.ZOMBIE);
		zombie.setBaby(false);
		zombie.setVillager(false);
		zombie.setCustomName(ChatColor.translateAlternateColorCodes('&',
				config.getCombatLogCustomName().replace("<player>", player.getName())));
		zombie.setCustomNameVisible(true);
		zombie.setCanPickupItems(false);
		// CombatLog owns all drops and equipment persistence; the mob must not
		// collect or independently drop items. Prevent sunlight from burning it.
		zombie.setFireTicks(0);
		vitalsManager.applyToLogger(player, zombie, vitals);
		zombie.setRemoveWhenFarAway(false);
		long expiresAt = System.currentTimeMillis() + config.getCombatLogDespawnAfter() * 1000L;
		CombatLogRecord record = new CombatLogRecord(playerId, player.getName(), zombie.getUniqueId(), location, location,
				location.getWorld().getName(), contents, armor, heldSlot, vitals.getHealth(), vitals.getMaxHealth(),
				vitals.getEffects(),
				savedCombatDuration, expiresAt, false);
		pending.put(playerId, record);

		// The runtime record is authoritative. Equip immediately, then resend native
		// packets after the tracker has had time to register nearby viewers.
		inventoryManager.ensureEquipment(zombie, record);
		Runnable resendLoggerEquipment = () -> {
			if (!zombie.isValid())
				return;
			inventoryManager.ensureEquipment(zombie, record);
			inventoryManager.resendEquipment(zombie);
		};
		context.runLater(resendLoggerEquipment, 2L);
		context.runLater(resendLoggerEquipment, 10L);
		context.runLater(resendLoggerEquipment, 40L);
		savePending();
		player.getInventory().clear();
		player.getInventory().setArmorContents(new ItemStack[4]);
		player.updateInventory();
		scheduleExpiry(record);
		plugin.getLogger().info("CombatLog: spawned logger for " + player.getName() + ".");
	}

	void handleJoin(PlayerJoinEvent event) {
		Player player = event.getPlayer();
		CombatLogRecord record = pending.get(player.getUniqueId());
		if (record == null)
			return;
		// Tell SpawnService that this join is being handled by CombatLog first.
		player.setMetadata("gdib.combatlog.join-restore", new FixedMetadataValue(plugin, true));
		context.runSync(() -> {
			CombatLogRecord current = pending.get(player.getUniqueId());
			if (current == null || !player.isOnline())
				return;
			if (current.deathPending) {
				// The logger was killed (or removed by Peaceful). The saved inventory
				// has already been dropped, so never restore it. Clear the old combat
				// timer before causing the player's real death; this allows Spawn's
				// PlayerRespawnEvent handler to apply teleport-on-respawn normally.
				combat.reset(player);
				if (!player.isDead() && player.getHealth() > 0.0D) {
					player.setHealth(0.0D);
				}
				plugin.getLogger().info("CombatLog: applying pending death to " + player.getName()
						+ "; normal server/Spawn respawn handling will choose the destination.");
				clearJoinRestoreMarkerLater(player);
				return;
			}

			Entity logger = loggerManager.findLogger(current, true);
			if (logger instanceof Zombie)
				syncLoggerState((Zombie) logger, current);
			Location returnLocation = logger == null ? current.lastLocation : logger.getLocation().clone();
			if (returnLocation != null && returnLocation.getWorld() != null)
				player.teleport(returnLocation);
			if (logger != null)
				logger.remove();
			inventoryManager.restoreInventory(player, current);
			vitalsManager.restoreToPlayer(player, current);
			removeExisting(player.getUniqueId(), true);
			plugin.getLogger().info(
					"CombatLog: restored inventory for " + player.getName() + " at the logger's latest location.");
			clearJoinRestoreMarkerLater(player);
		});
	}

	private void clearJoinRestoreMarkerLater(Player player) {
		context.runLater(() -> {
			if (player != null)
				player.removeMetadata("gdib.combatlog.join-restore", plugin);
		}, 4L);
	}

	void handleRespawn(PlayerRespawnEvent event) {
		CombatLogRecord record = pending.get(event.getPlayer().getUniqueId());
		if (record == null || !record.deathPending)
			return;

		// Do not override the respawn destination here. Bukkit's normal respawn
		// destination must be preserved, and SpawnService may replace it when
		// spawn.teleport-on-respawn is enabled.
		pending.remove(record.playerId);
		cancelExpiry(record.playerId);
		savePending();
		plugin.getLogger().info("CombatLog: cleared death-pending record for " + record.playerName
				+ "; respawn destination left to Bukkit/Spawn.");
	}

	void handleLoggerDamaged(EntityDamageEvent event) {
		if (!(event.getEntity() instanceof Zombie))
			return;
		if (event.getFinalDamage() <= 0.0D)
			return;

		Zombie zombie = (Zombie) event.getEntity();
		CombatLogRecord record = loggerManager.findRecord(zombie.getUniqueId());
		if (record == null || record.deathPending)
			return;

		// Vanilla 1.8 armor wear is based on incoming damage / 4, with a
		// minimum of one durability point for a positive hit. We defer one
		// tick so native damage processing can finish before deciding whether
		// the server already wore the armor.
		int wearPoints = Math.max(1, (int) (event.getDamage() / 4.0D));
		inventoryManager.queueArmorWear(zombie, record, wearPoints);
	}

	void handleLoggerAttack(EntityDamageByEntityEvent event) {
		if (!(event.getDamager() instanceof Zombie) || !(event.getEntity() instanceof Player))
			return;
		if (event.getFinalDamage() <= 0.0D)
			return;
		Zombie zombie = (Zombie) event.getDamager();
		CombatLogRecord record = loggerManager.findRecord(zombie.getUniqueId());
		if (record == null || record.deathPending)
			return;

		combat.tag(record.playerId, record.combatDurationSeconds);
		inventoryManager.damageLoggerWeapon(zombie, record);
	}

	void handleLoggerDeath(EntityDeathEvent event) {
		Entity entity = event.getEntity();
		if (!(entity instanceof Zombie))
			return;
		CombatLogRecord record = loggerManager.findRecord(entity.getUniqueId());
		if (record == null)
			return;

		Location deathLocation = entity.getLocation().clone();
		inventoryManager.flushArmorWear((Zombie) entity, record);
		syncLoggerState((Zombie) entity, record);
		event.getDrops().clear();
		inventoryManager.dropSavedInventory(deathLocation, record);
		markLoggerKilled(record, deathLocation);
		broadcast("combat.zombie-killed", record.playerName, deathLocation);
		plugin.getLogger().info("CombatLog: logger for " + record.playerName + " was killed; inventory dropped.");
	}

	/**
	 * Detects hostile logger removal by Peaceful difficulty, which does not
	 * reliably fire EntityDeathEvent.
	 */
	private void monitorLoggers() {
		for (CombatLogRecord record : new ArrayList<>(pending.values())) {
			if (record.deathPending || record.zombieId == null)
				continue;
			World world = Bukkit.getWorld(record.worldName);
			if (world == null)
				continue;
			Entity entity = loggerManager.findLogger(record, false);
			if (entity != null) {
				record.lastLocation = entity.getLocation().clone();
				if (entity instanceof Zombie) {
					syncLoggerState((Zombie) entity, record);
					if (inventoryManager.ensureEquipment((Zombie) entity, record)) {
						inventoryManager.resendEquipment((Zombie) entity);
					}
				}
			}
			if (world.getDifficulty() == Difficulty.PEACEFUL) {
				Location dropLocation = entity == null ? record.lastLocation : entity.getLocation().clone();
				if (entity != null)
					entity.remove();
				if (dropLocation != null && dropLocation.getWorld() != null) {
					inventoryManager.dropSavedInventory(dropLocation, record);
					markLoggerKilled(record, dropLocation);
					broadcast("combat.zombie-killed", record.playerName, dropLocation);
					plugin.getLogger().info("CombatLog: logger for " + record.playerName
							+ " was removed because the world difficulty became PEACEFUL; inventory dropped.");
				}
			} else if (entity != null) {
				savePending();
			}
		}
	}

	private void markLoggerKilled(CombatLogRecord record, Location deathLocation) {
		record.zombieId = null;
		record.lastLocation = deathLocation.clone();
		record.deathPending = true;
		record.expiresAt = 0L;
		cancelExpiry(record.playerId);
		savePending();
	}

	/** Synchronizes the live zombie state into the persistent owner snapshot. */
	private void syncLoggerState(Zombie zombie, CombatLogRecord record) {
		if (zombie == null || record == null)
			return;
		// Do not copy equipment from the zombie. CombatLogRecord is authoritative;
		// legitimate weapon durability changes are persisted explicitly.
		vitalsManager.syncFromLogger(zombie, record);
		record.lastLocation = zombie.getLocation().clone();
	}


	private void scheduleExpiry(CombatLogRecord record) {
		loggerManager.scheduleExpiry(record, () -> {
			CombatLogRecord current = pending.get(record.playerId);
			if (current == null || current.zombieId == null || !current.zombieId.equals(record.zombieId))
				return;
			Entity logger = loggerManager.findLogger(current, false);
			if (logger != null) {
				current.lastLocation = logger.getLocation().clone();
				logger.remove();
			}
			current.zombieId = null;
			current.expiresAt = 0L;
			savePending();
		});
	}

	private void loadPending() {
		pending.putAll(storage.load());
		for (CombatLogRecord record : new ArrayList<>(pending.values())) {
			if (record.zombieId != null && record.expiresAt > System.currentTimeMillis()) {
				scheduleExpiry(record);
			} else if (record.zombieId != null && record.expiresAt <= System.currentTimeMillis()) {
				Entity logger = loggerManager.findLogger(record, false);
				if (logger != null) {
					record.lastLocation = logger.getLocation().clone();
					logger.remove();
				}
				record.zombieId = null;
				record.expiresAt = 0L;
			}
		}
		savePending();
	}


	private void removeExisting(UUID playerId, boolean removeRecord) {
		CombatLogRecord record = pending.get(playerId);
		if (record == null)
			return;
		cancelExpiry(playerId);
		if (record.zombieId != null) {
			Entity logger = loggerManager.findLogger(record, false);
			if (logger != null)
				logger.remove();
		}
		if (removeRecord) {
			pending.remove(playerId);
			savePending();
		}
	}

	private void cancelExpiry(UUID playerId) {
		loggerManager.cancelExpiry(playerId);
	}


	private ItemStack[] cloneItems(ItemStack[] items) {
		if (items == null)
			return new ItemStack[0];
		ItemStack[] copy = new ItemStack[items.length];
		for (int i = 0; i < items.length; i++)
			copy[i] = cloneItem(items[i]);
		return copy;
	}

	private ItemStack cloneItem(ItemStack item) {
		return item == null ? null : item.clone();
	}

	private void broadcast(String path, String playerName, Location location) {
		Map<String, String> placeholders = new HashMap<>();
		placeholders.put("player", playerName);
		placeholders.put("world",
				location == null || location.getWorld() == null ? "unknown" : location.getWorld().getName());
		placeholders.put("x", location == null ? "0" : String.valueOf(location.getBlockX()));
		placeholders.put("y", location == null ? "0" : String.valueOf(location.getBlockY()));
		placeholders.put("z", location == null ? "0" : String.valueOf(location.getBlockZ()));
		messages.broadcast(messages.get(path, placeholders));
	}

	private void savePending() {
		storage.save(pending);
	}

	void shutdown() {
		loggerManager.shutdown();
		for (CombatLogRecord record : pending.values()) {
			Entity logger = loggerManager.findLogger(record, false);
			if (logger instanceof Zombie) {
				inventoryManager.flushArmorWear((Zombie) logger, record);
				record.lastLocation = logger.getLocation().clone();
				syncLoggerState((Zombie) logger, record);
			}
		}
		inventoryManager.shutdown();
		savePending();
	}


}
