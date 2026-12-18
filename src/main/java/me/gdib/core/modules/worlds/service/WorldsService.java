package me.gdib.core.modules.worlds.service;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.plugin.Plugin;
import me.gdib.core.kernel.ModuleContext;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.spawn.service.SpawnService;

/**
 * Global world access and protection rules. All state is transient and owned by
 * this module; disabling it restores normal Bukkit behavior.
 */
public final class WorldsService implements Listener {

	public static final String BUILD_PERMISSION = "gdib.command.buildmode";
	public static final String BUILD_OTHERS_PERMISSION = "gdib.command.buildmode.others";

	private final Plugin plugin;
	private final ModuleContext context;
	private final MessageManager messages;
	private final SpawnService spawnService;
	private final Set<String> allowedWorlds;
	private final Set<UUID> buildModePlayers;
	private final boolean canBuild;
	private final boolean canBreak;
	private final boolean fallDamage;
	private final boolean canMobGrief;
	private boolean closed;

	public WorldsService(Plugin plugin, MessageManager messages, SpawnService spawnService, Set<String> allowedWorlds,
			boolean canBuild, boolean canBreak, boolean fallDamage, boolean canMobGrief, ModuleContext context) {
		if (plugin == null || messages == null)
			throw new IllegalArgumentException("WorldsService dependencies cannot be null");
		this.plugin = plugin;
		this.context = java.util.Objects.requireNonNull(context, "ModuleContext cannot be null");
		this.messages = messages;
		this.spawnService = spawnService;
		this.allowedWorlds = Collections.unmodifiableSet(new LinkedHashSet<>(allowedWorlds));
		this.canBuild = canBuild;
		this.canBreak = canBreak;
		this.fallDamage = fallDamage;
		this.canMobGrief = canMobGrief;
		this.buildModePlayers = new HashSet<>();
	}

	public boolean isWorldAllowed(World world) {
		return world != null && allowedWorlds.contains(world.getName().toLowerCase(java.util.Locale.ROOT));
	}

	public boolean isBuildMode(Player player) {
		return player != null && buildModePlayers.contains(player.getUniqueId());
	}

	public boolean setBuildMode(Player player, boolean enabled) {
		if (closed || player == null || !player.isOnline())
			return false;
		if (enabled)
			buildModePlayers.add(player.getUniqueId());
		else
			buildModePlayers.remove(player.getUniqueId());
		return true;
	}

	public boolean toggleBuildMode(Player player) {
		boolean enabled = !isBuildMode(player);
		return setBuildMode(player, enabled) && enabled;
	}

	public Set<String> getAllowedWorlds() {
		return allowedWorlds;
	}

	/**
	 * Called after enable/reload to remove players from worlds no longer allowed.
	 */
	public void enforceOnlinePlayers() {
		ensureOpen();
		for (Player player : Bukkit.getOnlinePlayers()) {
			if (!isWorldAllowed(player.getWorld())) {
				if (!teleportToSafeSpawn(player)) {
					plugin.getLogger().severe("Could not move " + player.getName() + " out of disallowed world '"
							+ player.getWorld().getName() + "': no valid allowed spawn location is available.");
				}
			}
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onPlayerTeleport(PlayerTeleportEvent event) {
		if (event.getTo() == null || event.getTo().getWorld() == null)
			return;
		if (!isWorldAllowed(event.getTo().getWorld())) {
			event.setCancelled(true);
			if (event.getPlayer().isOnline()) {
				event.getPlayer().sendMessage(messages.get("worlds.access-denied"));
			}
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
		Player player = event.getPlayer();
		if (!isWorldAllowed(player.getWorld())) {
			context.runSync(() -> {
				if (!closed && player.isOnline() && !isWorldAllowed(player.getWorld())) {
					if (!teleportToSafeSpawn(player)) {
						plugin.getLogger().severe("No valid allowed spawn available for " + player.getName()
								+ " in disallowed world '" + player.getWorld().getName() + "'.");
					}
				}
			});
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerJoin(PlayerJoinEvent event) {
		Player player = event.getPlayer();
		context.runLater(() -> {
			if (!closed && player.isOnline() && !isWorldAllowed(player.getWorld())) {
				if (!teleportToSafeSpawn(player)) {
					plugin.getLogger().severe("No valid allowed spawn available for " + player.getName()
							+ " after joining in disallowed world '" + player.getWorld().getName() + "'.");
				}
			}
		}, 1L);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onBlockPlace(BlockPlaceEvent event) {
		if (!isWorldAllowed(event.getBlock().getWorld()))
			return;
		if (!canBuild && !isBuildMode(event.getPlayer()))
			event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onBlockBreak(BlockBreakEvent event) {
		if (!isWorldAllowed(event.getBlock().getWorld()))
			return;
		if (!canBreak && !isBuildMode(event.getPlayer()))
			event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onBucketEmpty(PlayerBucketEmptyEvent event) {
		if (isWorldAllowed(event.getBlockClicked().getWorld()) && !canBuild && !isBuildMode(event.getPlayer()))
			event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onBucketFill(PlayerBucketFillEvent event) {
		if (isWorldAllowed(event.getBlockClicked().getWorld()) && !canBreak && !isBuildMode(event.getPlayer()))
			event.setCancelled(true);
	}

	/**
	 * Prevents explosion block damage in protected worlds without cancelling entity
	 * damage.
	 */
	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onEntityExplode(EntityExplodeEvent event) {
		if (!canMobGrief && isWorldAllowed(event.getLocation().getWorld()))
			event.blockList().clear();
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onBlockExplode(BlockExplodeEvent event) {
		if (!canMobGrief && isWorldAllowed(event.getBlock().getWorld()))
			event.blockList().clear();
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onFallDamage(EntityDamageEvent event) {
		if (!fallDamage && event.getEntity() instanceof Player && event.getCause() == EntityDamageEvent.DamageCause.FALL
				&& isWorldAllowed(event.getEntity().getWorld())) {
			event.setCancelled(true);
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerQuit(PlayerQuitEvent event) {
		buildModePlayers.remove(event.getPlayer().getUniqueId());
	}

	private boolean teleportToSafeSpawn(Player player) {
		Location destination = null;
		if (spawnService != null)
			destination = spawnService.getSpawnLocation();

		if (destination == null || destination.getWorld() == null || !isWorldAllowed(destination.getWorld())) {
			destination = findFallbackSpawn();
		}

		if (destination == null)
			return false;

		return player.teleport(destination);
	}

	private Location findFallbackSpawn() {
		for (String worldName : allowedWorlds) {
			World world = Bukkit.getWorld(worldName);
			if (world != null)
				return world.getSpawnLocation();
		}
		return null;
	}

	public void shutdown() {
		if (closed)
			return;
		closed = true;
		buildModePlayers.clear();
	}

	private void ensureOpen() {
		if (closed)
			throw new IllegalStateException("WorldsService is closed");
	}
}
