package me.gdib.core.modules.combat.log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.scheduler.BukkitTask;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.combat.config.CombatConfig;

/** Handles combat logout punishment and persistent zombie combat loggers. */
public final class CombatLogListener implements Listener {
    private static final long MONITOR_INTERVAL_TICKS = 20L;

    private final Plugin plugin;
    private final CombatService combat;
    private final CombatConfig config;
    private final MessageManager messages;
    private final CombatLoggerEquipmentSynchronizer equipmentSynchronizer;
    private final File dataFile;
    private final Map<UUID, PendingLogger> pending = new HashMap<>();
    private final Map<UUID, BukkitTask> expiryTasks = new HashMap<>();
    private final Map<UUID, PendingArmorWear> armorWearTasks = new HashMap<>();
    private final BukkitTask monitorTask;
    private YamlConfiguration storage;

    public CombatLogListener(Plugin plugin, CombatService combat, CombatConfig config, MessageManager messages) {
        if (plugin == null || combat == null || config == null || messages == null)
            throw new IllegalArgumentException("CombatLog dependencies are required");
        this.plugin = plugin;
        this.combat = combat;
        this.config = config;
        this.messages = messages;
        this.equipmentSynchronizer = new CombatLoggerEquipmentSynchronizer(plugin);
        this.dataFile = new File(plugin.getDataFolder(), "combat-logs.yml");
        loadPending();
        this.monitorTask = Bukkit.getScheduler().runTaskTimer(plugin, this::monitorLoggers,
                MONITOR_INTERVAL_TICKS, MONITOR_INTERVAL_TICKS);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (!combat.isInCombat(playerId)) return;

        plugin.getLogger().info("CombatLog: detected combat logout for " + player.getName()
                + " (kill-on-quit=" + config.isKillOnQuitEnabled() + ").");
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
            if (healthBefore > 0.0D && !player.isDead()) player.damage(Math.max(healthBefore + 1.0D, 100.0D));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "CombatLog: normal lethal damage failed for " + player.getName() + "; using health fallback.", exception);
        }
        if (!player.isDead() && player.getHealth() > 0.0D) {
            try { player.setHealth(0.0D); }
            catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "CombatLog: could not force logout death for " + player.getName() + ".", exception);
            }
        }
        plugin.getLogger().info("CombatLog: logout punishment processed for " + player.getName()
                + " (health " + healthBefore + " -> " + player.getHealth() + ", dead=" + player.isDead() + ").");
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
        double savedMaxHealth = Math.max(1.0D, player.getMaxHealth());
        double savedHealth = Math.max(0.5D, Math.min(player.getHealth(), savedMaxHealth));
        List<PotionEffect> savedEffects = new ArrayList<>(player.getActivePotionEffects());
        double savedCombatDuration = combat.getDurationSeconds(playerId);
        if (savedCombatDuration <= 0.0D) savedCombatDuration = 30.0D;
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
        try {
            zombie.setMaxHealth(savedMaxHealth);
            for (PotionEffect effect : savedEffects) {
                zombie.addPotionEffect(new PotionEffect(effect.getType(), effect.getDuration(),
                        effect.getAmplifier(), effect.isAmbient()), true);
            }
            // Apply after the player's effects so sunlight protection remains active.
            zombie.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE,
                    Integer.MAX_VALUE, 0, false), true);
            zombie.setHealth(Math.max(0.5D, Math.min(savedHealth, zombie.getMaxHealth())));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "CombatLog: could not fully copy health/effects for " + player.getName() + ".", exception);
        }
        zombie.setRemoveWhenFarAway(false);
        long expiresAt = System.currentTimeMillis() + config.getCombatLogDespawnAfter() * 1000L;
        PendingLogger record = new PendingLogger(playerId, player.getName(), zombie.getUniqueId(),
                location, location, location.getWorld().getName(), contents, armor, heldSlot,
                savedHealth, savedMaxHealth, savedEffects, savedCombatDuration, expiresAt, false);
        pending.put(playerId, record);

        // PendingLogger is authoritative. Equip immediately, then resend native
        // packets after the tracker has had time to register nearby viewers.
        ensureEquipment(zombie, record);
        Runnable resendLoggerEquipment = () -> {
            if (!zombie.isValid()) return;
            ensureEquipment(zombie, record);
            equipmentSynchronizer.resend(zombie);
        };
        Bukkit.getScheduler().runTaskLater(plugin, resendLoggerEquipment, 2L);
        Bukkit.getScheduler().runTaskLater(plugin, resendLoggerEquipment, 10L);
        Bukkit.getScheduler().runTaskLater(plugin, resendLoggerEquipment, 40L);
        savePending();
        player.getInventory().clear();
        player.getInventory().setArmorContents(new ItemStack[4]);
        player.updateInventory();
        scheduleExpiry(record);
        plugin.getLogger().info("CombatLog: spawned logger for " + player.getName() + ".");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PendingLogger record = pending.get(player.getUniqueId());
        if (record == null) return;
        // Tell SpawnService that this join is being handled by CombatLog first.
        player.setMetadata("gdib.combatlog.join-restore", new FixedMetadataValue(plugin, true));
        Bukkit.getScheduler().runTask(plugin, () -> {
            PendingLogger current = pending.get(player.getUniqueId());
            if (current == null || !player.isOnline()) return;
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

            Entity logger = findLogger(current, true);
            if (logger instanceof Zombie) syncLoggerState((Zombie) logger, current);
            Location returnLocation = logger == null ? current.lastLocation : logger.getLocation().clone();
            if (returnLocation != null && returnLocation.getWorld() != null) player.teleport(returnLocation);
            if (logger != null) logger.remove();
            restoreInventory(player, current);
            restoreVitals(player, current);
            removeExisting(player.getUniqueId(), true);
            plugin.getLogger().info("CombatLog: restored inventory for " + player.getName()
                    + " at the logger's latest location.");
            clearJoinRestoreMarkerLater(player);
        });
    }

    private void clearJoinRestoreMarkerLater(Player player) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player != null) player.removeMetadata("gdib.combatlog.join-restore", plugin);
        }, 4L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCombatLoggerRespawn(PlayerRespawnEvent event) {
        PendingLogger record = pending.get(event.getPlayer().getUniqueId());
        if (record == null || !record.deathPending) return;

        // Do not override the respawn destination here. Bukkit's normal respawn
        // destination must be preserved, and SpawnService may replace it when
        // spawn.teleport-on-respawn is enabled.
        pending.remove(record.playerId);
        cancelExpiry(record.playerId);
        savePending();
        plugin.getLogger().info("CombatLog: cleared death-pending record for " + record.playerName
                + "; respawn destination left to Bukkit/Spawn.");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLoggerDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Zombie)) return;
        if (event.getFinalDamage() <= 0.0D) return;

        Zombie zombie = (Zombie) event.getEntity();
        PendingLogger record = findRecord(zombie.getUniqueId());
        if (record == null || record.deathPending) return;

        // Vanilla 1.8 armor wear is based on incoming damage / 4, with a
        // minimum of one durability point for a positive hit. We defer one
        // tick so native damage processing can finish before deciding whether
        // the server already wore the armor.
        int wearPoints = Math.max(1, (int) (event.getDamage() / 4.0D));
        queueArmorWear(zombie, record, wearPoints);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLoggerAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Zombie) || !(event.getEntity() instanceof Player)) return;
        if (event.getFinalDamage() <= 0.0D) return;
        Zombie zombie = (Zombie) event.getDamager();
        PendingLogger record = findRecord(zombie.getUniqueId());
        if (record == null || record.deathPending) return;

        combat.tag(record.playerId, record.combatDurationSeconds);
        damageLoggerWeapon(zombie, record);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLoggerDeath(EntityDeathEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Zombie)) return;
        PendingLogger record = findRecord(entity.getUniqueId());
        if (record == null) return;

        Location deathLocation = entity.getLocation().clone();
        flushArmorWear((Zombie) entity, record);
        syncLoggerState((Zombie) entity, record);
        event.getDrops().clear();
        dropSavedInventory(deathLocation, record);
        markLoggerKilled(record, deathLocation);
        broadcast("combat.zombie-killed", record.playerName, deathLocation);
        plugin.getLogger().info("CombatLog: logger for " + record.playerName + " was killed; inventory dropped.");
    }

    /** Detects hostile logger removal by Peaceful difficulty, which does not reliably fire EntityDeathEvent. */
    private void monitorLoggers() {
        for (PendingLogger record : new ArrayList<>(pending.values())) {
            if (record.deathPending || record.zombieId == null) continue;
            World world = Bukkit.getWorld(record.worldName);
            if (world == null) continue;
            Entity entity = findLogger(record, false);
            if (entity != null) {
                record.lastLocation = entity.getLocation().clone();
                if (entity instanceof Zombie) {
                    syncLoggerState((Zombie) entity, record);
                    if (ensureEquipment((Zombie) entity, record)) {
                        equipmentSynchronizer.resend((Zombie) entity);
                    }
                }
            }
            if (world.getDifficulty() == Difficulty.PEACEFUL) {
                Location dropLocation = entity == null ? record.lastLocation : entity.getLocation().clone();
                if (entity != null) entity.remove();
                if (dropLocation != null && dropLocation.getWorld() != null) {
                    dropSavedInventory(dropLocation, record);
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

    private void markLoggerKilled(PendingLogger record, Location deathLocation) {
        record.zombieId = null;
        record.lastLocation = deathLocation.clone();
        record.deathPending = true;
        record.expiresAt = 0L;
        cancelExpiry(record.playerId);
        savePending();
    }

    /**
     * PendingLogger is authoritative. The zombie is only the in-world
     * representation; if its equipment differs, restore the saved snapshot.
     */
    private boolean ensureEquipment(Zombie zombie, PendingLogger record) {
        if (zombie == null || record == null || !zombie.isValid()) return false;
        boolean changed = false;

        zombie.setBaby(false);
        zombie.setVillager(false);
        zombie.setCanPickupItems(false);
        zombie.setFireTicks(0);

        EntityEquipment equipment = zombie.getEquipment();
        ItemStack[] savedArmor = record.armor;
        ItemStack[] currentArmor = equipment.getArmorContents();

        if (!sameItem(slot(savedArmor, 0), slot(currentArmor, 0))) {
            equipment.setBoots(cloneItem(slot(savedArmor, 0)));
            changed = true;
        }
        if (!sameItem(slot(savedArmor, 1), slot(currentArmor, 1))) {
            equipment.setLeggings(cloneItem(slot(savedArmor, 1)));
            changed = true;
        }
        if (!sameItem(slot(savedArmor, 2), slot(currentArmor, 2))) {
            equipment.setChestplate(cloneItem(slot(savedArmor, 2)));
            changed = true;
        }
        if (!sameItem(slot(savedArmor, 3), slot(currentArmor, 3))) {
            equipment.setHelmet(cloneItem(slot(savedArmor, 3)));
            changed = true;
        }

        ItemStack savedHand = record.heldSlot >= 0 && record.heldSlot < record.contents.length
                ? record.contents[record.heldSlot] : null;
        if (!sameItem(savedHand, equipment.getItemInHand())) {
            equipment.setItemInHand(cloneItem(savedHand));
            changed = true;
        }

        // gdibCore owns drops and persists the authoritative inventory itself.
        equipment.setItemInHandDropChance(0.0F);
        equipment.setBootsDropChance(0.0F);
        equipment.setLeggingsDropChance(0.0F);
        equipment.setChestplateDropChance(0.0F);
        equipment.setHelmetDropChance(0.0F);

        if (!zombie.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)) {
            zombie.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE,
                    Integer.MAX_VALUE, 0, false), true);
        }
        return changed;
    }

    private ItemStack slot(ItemStack[] items, int index) {
        return items != null && index >= 0 && index < items.length ? items[index] : null;
    }

    private boolean sameItem(ItemStack first, ItemStack second) {
        boolean firstEmpty = first == null || first.getType() == org.bukkit.Material.AIR;
        boolean secondEmpty = second == null || second.getType() == org.bukkit.Material.AIR;
        if (firstEmpty || secondEmpty) return firstEmpty && secondEmpty;
        return first.equals(second);
    }

    private void queueArmorWear(Zombie zombie, PendingLogger record, int wearPoints) {
        UUID zombieId = zombie.getUniqueId();
        PendingArmorWear pendingWear = armorWearTasks.get(zombieId);
        if (pendingWear == null) {
            pendingWear = new PendingArmorWear(cloneItems(zombie.getEquipment().getArmorContents()));
            armorWearTasks.put(zombieId, pendingWear);
        }
        pendingWear.wearPoints += Math.max(1, wearPoints);

        if (pendingWear.task == null) {
            PendingArmorWear scheduled = pendingWear;
            scheduled.task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (armorWearTasks.get(zombieId) != scheduled) return;
                armorWearTasks.remove(zombieId);
                scheduled.task = null;
                if (!zombie.isValid()) return;
                applyPendingArmorWear(zombie, record, scheduled);
            }, 1L);
        }
    }

    private void flushArmorWear(Zombie zombie, PendingLogger record) {
        if (zombie == null || record == null) return;
        PendingArmorWear pendingWear = armorWearTasks.remove(zombie.getUniqueId());
        if (pendingWear == null) return;
        if (pendingWear.task != null) pendingWear.task.cancel();
        pendingWear.task = null;
        applyPendingArmorWear(zombie, record, pendingWear);
    }

    /**
     * Uses the post-damage equipment when vanilla already changed durability.
     * If it did not, applies the expected wear ourselves. This prevents a
     * vanilla + plugin double-damage on forks that already wear mob armor.
     */
    private void applyPendingArmorWear(Zombie zombie, PendingLogger record, PendingArmorWear pendingWear) {
        if (zombie == null || record == null || pendingWear == null) return;

        EntityEquipment equipment = zombie.getEquipment();
        ItemStack[] currentArmor = equipment.getArmorContents();
        ItemStack[] updatedArmor = cloneItems(record.armor);
        boolean changed = false;

        for (int slot = 0; slot < 4; slot++) {
            ItemStack saved = slot(updatedArmor, slot);
            ItemStack before = slot(pendingWear.baselineArmor, slot);
            ItemStack current = slot(currentArmor, slot);

            if (saved == null || saved.getType() == org.bukkit.Material.AIR) continue;

            // A native durability change (or native break) has already happened.
            boolean beforePresent = before != null && before.getType() != org.bukkit.Material.AIR;
            boolean currentPresent = current != null && current.getType() != org.bukkit.Material.AIR;
            if (beforePresent && !currentPresent) {
                updatedArmor[slot] = null;
                changed = true;
                continue;
            }
            if (beforePresent && currentPresent && sameItemIgnoringDurability(before, current)
                    && current.getDurability() > before.getDurability()) {
                updatedArmor[slot] = cloneItem(current);
                changed = true;
                continue;
            }

            // The live item may be absent because another routine temporarily
            // removed it; use the persistent snapshot as the authoritative item.
            ItemStack worn = cloneItem(saved);
            short maximum = worn.getType().getMaxDurability();
            if (maximum <= 0) continue;

            int unbreaking = worn.getEnchantmentLevel(Enchantment.DURABILITY);
            int actualWear = 0;
            for (int point = 0; point < pendingWear.wearPoints; point++) {
                if (unbreaking <= 0 || ThreadLocalRandom.current().nextInt(unbreaking + 1) == 0) {
                    actualWear++;
                }
            }
            if (actualWear <= 0) continue;

            int nextDamage = worn.getDurability() + actualWear;
            if (nextDamage >= maximum) {
                updatedArmor[slot] = null;
            } else {
                worn.setDurability((short) nextDamage);
                updatedArmor[slot] = worn;
            }
            changed = true;
        }

        if (!changed) return;

        record.armor = cloneItems(updatedArmor);
        equipment.setArmorContents(cloneItems(record.armor));
        equipment.setBootsDropChance(0.0F);
        equipment.setLeggingsDropChance(0.0F);
        equipment.setChestplateDropChance(0.0F);
        equipment.setHelmetDropChance(0.0F);
        savePending();
        equipmentSynchronizer.resend(zombie);
    }

    private boolean sameItemIgnoringDurability(ItemStack first, ItemStack second) {
        boolean firstEmpty = first == null || first.getType() == org.bukkit.Material.AIR;
        boolean secondEmpty = second == null || second.getType() == org.bukkit.Material.AIR;
        if (firstEmpty || secondEmpty) return firstEmpty && secondEmpty;
        if (first.getType() != second.getType()) return false;
        ItemStack firstCopy = first.clone();
        ItemStack secondCopy = second.clone();
        firstCopy.setDurability((short) 0);
        secondCopy.setDurability((short) 0);
        return firstCopy.isSimilar(secondCopy);
    }

    private void damageLoggerWeapon(Zombie zombie, PendingLogger record) {
        EntityEquipment equipment = zombie.getEquipment();
        ItemStack weapon = equipment.getItemInHand();
        if (weapon == null || weapon.getType() == org.bukkit.Material.AIR) return;
        short maximum = weapon.getType().getMaxDurability();
        if (maximum <= 0) return;

        int unbreaking = weapon.getEnchantmentLevel(Enchantment.DURABILITY);
        boolean wears;
        if (unbreaking <= 0) {
            wears = true;
        } else {
            wears = ThreadLocalRandom.current().nextInt(unbreaking + 1) == 0;
        }
        if (!wears) return;

        int nextDamage = weapon.getDurability() + 1;
        if (nextDamage >= maximum) {
            equipment.setItemInHand(null);
            if (record.heldSlot >= 0 && record.heldSlot < record.contents.length) {
                record.contents[record.heldSlot] = null;
            }
        } else {
            weapon.setDurability((short) nextDamage);
            equipment.setItemInHand(weapon);
            if (record.heldSlot >= 0 && record.heldSlot < record.contents.length) {
                record.contents[record.heldSlot] = cloneItem(weapon);
            }
        }
        savePending();
    }

    /** Synchronizes the live zombie state into the persistent owner snapshot. */
    private void syncLoggerState(Zombie zombie, PendingLogger record) {
        if (zombie == null || record == null) return;
        // Do not copy equipment from the zombie. PendingLogger is authoritative;
        // legitimate weapon durability changes are persisted explicitly.
        record.health = Math.max(0.0D, zombie.getHealth());
        record.maxHealth = Math.max(1.0D, zombie.getMaxHealth());
        record.effects.clear();
        record.effects.addAll(zombie.getActivePotionEffects());
        record.lastLocation = zombie.getLocation().clone();
    }

    /** Restores the logger's final health and active effects to its owner on reconnect. */
    private void restoreVitals(Player player, PendingLogger record) {
        try {
            for (PotionEffect active : new ArrayList<>(player.getActivePotionEffects())) {
                player.removePotionEffect(active.getType());
            }
            for (PotionEffect effect : record.effects) {
                player.addPotionEffect(new PotionEffect(effect.getType(), effect.getDuration(),
                        effect.getAmplifier(), effect.isAmbient()), true);
            }
            double max = Math.max(1.0D, Math.min(record.maxHealth, player.getMaxHealth()));
            double health = Math.max(0.5D, Math.min(record.health, max));
            player.setHealth(health);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "CombatLog: could not restore final health/effects for " + player.getName() + ".", exception);
        }
    }

    private void dropSavedInventory(Location location, PendingLogger record) {
        for (ItemStack item : record.contents) if (item != null && item.getType() != org.bukkit.Material.AIR)
            location.getWorld().dropItemNaturally(location, item.clone());
        for (ItemStack item : record.armor) if (item != null && item.getType() != org.bukkit.Material.AIR)
            location.getWorld().dropItemNaturally(location, item.clone());
    }

    private void scheduleExpiry(PendingLogger record) {
        cancelExpiry(record.playerId);
        long remaining = Math.max(1L, record.expiresAt - System.currentTimeMillis());
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            PendingLogger current = pending.get(record.playerId);
            if (current == null || current.zombieId == null || !current.zombieId.equals(record.zombieId)) return;
            Entity logger = findLogger(current, false);
            if (logger != null) {
                current.lastLocation = logger.getLocation().clone();
                logger.remove();
            }
            current.zombieId = null;
            current.expiresAt = 0L;
            savePending();
            expiryTasks.remove(record.playerId);
        }, Math.max(1L, remaining / 50L));
        expiryTasks.put(record.playerId, task);
    }

    private void loadPending() {
        storage = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection entries = storage.getConfigurationSection("entries");
        if (entries == null) return;
        for (String key : entries.getKeys(false)) {
            try {
                UUID playerId = UUID.fromString(key);
                String path = "entries." + key + ".";
                String worldName = storage.getString(path + "world");
                World world = worldName == null ? null : Bukkit.getWorld(worldName);
                Location initial = world == null ? null : new Location(world, storage.getDouble(path + "x"),
                        storage.getDouble(path + "y"), storage.getDouble(path + "z"),
                        (float) storage.getDouble(path + "yaw"), (float) storage.getDouble(path + "pitch"));
                Location last = world == null ? initial : new Location(world,
                        storage.getDouble(path + "last-x", initial == null ? 0.0D : initial.getX()),
                        storage.getDouble(path + "last-y", initial == null ? 0.0D : initial.getY()),
                        storage.getDouble(path + "last-z", initial == null ? 0.0D : initial.getZ()),
                        (float) storage.getDouble(path + "last-yaw", initial == null ? 0.0D : initial.getYaw()),
                        (float) storage.getDouble(path + "last-pitch", initial == null ? 0.0D : initial.getPitch()));
                List<ItemStack> contents = readItems(storage.getList(path + "inventory"));
                List<ItemStack> armor = readItems(storage.getList(path + "armor"));
                String zombieString = storage.getString(path + "zombie");
                UUID zombieId = zombieString == null || zombieString.isEmpty() ? null : UUID.fromString(zombieString);
                List<PotionEffect> effects = readEffects(storage.getMapList(path + "effects"));
                PendingLogger record = new PendingLogger(playerId, storage.getString(path + "name", "Unknown"),
                        zombieId, initial, last, worldName, contents.toArray(new ItemStack[0]),
                        armor.toArray(new ItemStack[0]), storage.getInt(path + "held-slot", 0),
                        storage.getDouble(path + "health", 20.0D), storage.getDouble(path + "max-health", 20.0D),
                        effects, storage.getDouble(path + "combat-duration", 30.0D),
                        storage.getLong(path + "expires-at"),
                        storage.getBoolean(path + "death-pending", false));
                pending.put(playerId, record);
                if (zombieId != null && record.expiresAt > System.currentTimeMillis()) scheduleExpiry(record);
                else if (zombieId != null && record.expiresAt <= System.currentTimeMillis()) {
                    Entity logger = findLogger(record, false);
                    if (logger != null) { record.lastLocation = logger.getLocation().clone(); logger.remove(); }
                    record.zombieId = null;
                    record.expiresAt = 0L;
                }
            } catch (Exception exception) {
                plugin.getLogger().log(Level.WARNING, "CombatLog: invalid pending record '" + key + "'.", exception);
            }
        }
        savePending();
    }

    private Entity findLogger(PendingLogger record, boolean forceChunkLoad) {
        if (record.zombieId == null) return null;
        World world = Bukkit.getWorld(record.worldName);
        if (world == null) return null;
        if (forceChunkLoad && record.lastLocation != null) {
            world.getChunkAt(record.lastLocation);
        }
        for (Entity entity : world.getEntities()) if (record.zombieId.equals(entity.getUniqueId())) return entity;
        return null;
    }

    private PendingLogger findRecord(UUID zombieId) {
        for (PendingLogger record : pending.values())
            if (zombieId.equals(record.zombieId)) return record;
        return null;
    }

    private List<PotionEffect> readEffects(List<Map<?, ?>> raw) {
        if (raw == null) return Collections.emptyList();
        List<PotionEffect> result = new ArrayList<>();
        for (Map<?, ?> values : raw) {
            Object name = values.get("type");
            if (name == null) continue;
            PotionEffectType type = PotionEffectType.getByName(String.valueOf(name));
            if (type == null) continue;
            int duration = number(values.get("duration"), 0);
            int amplifier = number(values.get("amplifier"), 0);
            boolean ambient = Boolean.parseBoolean(String.valueOf(values.get("ambient")));
            if (duration > 0) result.add(new PotionEffect(type, duration, amplifier, ambient));
        }
        return result;
    }

    private int number(Object value, int fallback) {
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    private List<ItemStack> readItems(List<?> raw) {
        if (raw == null) return Collections.emptyList();
        List<ItemStack> result = new ArrayList<>();
        for (Object value : raw) if (value instanceof ItemStack) result.add(((ItemStack) value).clone());
        return result;
    }

    private void restoreInventory(Player player, PendingLogger record) {
        player.getInventory().clear();
        player.getInventory().setArmorContents(new ItemStack[4]);
        for (ItemStack item : record.contents) {
            if (item == null || item.getType() == org.bukkit.Material.AIR) continue;
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(item.clone());
            for (ItemStack extra : overflow.values()) player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
        player.getInventory().setArmorContents(cloneItems(record.armor));
        if (record.heldSlot >= 0 && record.heldSlot < player.getInventory().getSize()) {
            player.getInventory().setHeldItemSlot(record.heldSlot);
        }
        player.updateInventory();
    }

    private void removeExisting(UUID playerId, boolean removeRecord) {
        PendingLogger record = pending.get(playerId);
        if (record == null) return;
        cancelExpiry(playerId);
        if (record.zombieId != null) {
            Entity logger = findLogger(record, false);
            if (logger != null) logger.remove();
        }
        if (removeRecord) { pending.remove(playerId); savePending(); }
    }

    private void cancelExpiry(UUID playerId) {
        BukkitTask task = expiryTasks.remove(playerId);
        if (task != null) task.cancel();
    }

    private ItemStack[] cloneItems(ItemStack[] items) {
        if (items == null) return new ItemStack[0];
        ItemStack[] copy = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) copy[i] = cloneItem(items[i]);
        return copy;
    }

    private ItemStack cloneItem(ItemStack item) { return item == null ? null : item.clone(); }

    private void broadcast(String path, String playerName, Location location) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", playerName);
        placeholders.put("world", location == null || location.getWorld() == null ? "unknown" : location.getWorld().getName());
        placeholders.put("x", location == null ? "0" : String.valueOf(location.getBlockX()));
        placeholders.put("y", location == null ? "0" : String.valueOf(location.getBlockY()));
        placeholders.put("z", location == null ? "0" : String.valueOf(location.getBlockZ()));
        messages.broadcast(messages.get(path, placeholders));
    }

    private void savePending() {
        if (storage == null) storage = new YamlConfiguration();
        storage.set("entries", null);
        for (PendingLogger record : pending.values()) {
            String path = "entries." + record.playerId + ".";
            storage.set(path + "name", record.playerName);
            storage.set(path + "world", record.worldName);
            storage.set(path + "x", record.location == null ? 0.0D : record.location.getX());
            storage.set(path + "y", record.location == null ? 0.0D : record.location.getY());
            storage.set(path + "z", record.location == null ? 0.0D : record.location.getZ());
            storage.set(path + "yaw", record.location == null ? 0.0F : record.location.getYaw());
            storage.set(path + "pitch", record.location == null ? 0.0F : record.location.getPitch());
            storage.set(path + "last-x", record.lastLocation == null ? 0.0D : record.lastLocation.getX());
            storage.set(path + "last-y", record.lastLocation == null ? 0.0D : record.lastLocation.getY());
            storage.set(path + "last-z", record.lastLocation == null ? 0.0D : record.lastLocation.getZ());
            storage.set(path + "last-yaw", record.lastLocation == null ? 0.0F : record.lastLocation.getYaw());
            storage.set(path + "last-pitch", record.lastLocation == null ? 0.0F : record.lastLocation.getPitch());
            storage.set(path + "zombie", record.zombieId == null ? "" : record.zombieId.toString());
            storage.set(path + "expires-at", record.expiresAt);
            storage.set(path + "death-pending", record.deathPending);
            storage.set(path + "inventory", asList(record.contents));
            storage.set(path + "armor", asList(record.armor));
            storage.set(path + "held-slot", record.heldSlot);
            storage.set(path + "health", record.health);
            storage.set(path + "max-health", record.maxHealth);
            List<Map<String, Object>> effectData = new ArrayList<>();
            for (PotionEffect effect : record.effects) {
                Map<String, Object> values = new HashMap<>();
                values.put("type", effect.getType().getName());
                values.put("duration", effect.getDuration());
                values.put("amplifier", effect.getAmplifier());
                values.put("ambient", effect.isAmbient());
                effectData.add(values);
            }
            storage.set(path + "effects", effectData);
            storage.set(path + "combat-duration", record.combatDurationSeconds);
        }
        try {
            if (!dataFile.getParentFile().exists() && !dataFile.getParentFile().mkdirs())
                throw new IOException("Could not create plugin data directory");
            storage.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE, "CombatLog: could not save combat-logs.yml.", exception);
        }
    }

    private List<ItemStack> asList(ItemStack[] items) {
        List<ItemStack> result = new ArrayList<>();
        if (items != null) for (ItemStack item : items) result.add(cloneItem(item));
        return result;
    }

    public void shutdown() {
        if (monitorTask != null) monitorTask.cancel();
        for (PendingLogger record : pending.values()) {
            Entity logger = findLogger(record, false);
            if (logger instanceof Zombie) {
                flushArmorWear((Zombie) logger, record);
                record.lastLocation = logger.getLocation().clone();
                syncLoggerState((Zombie) logger, record);
            }
        }
        for (PendingArmorWear wear : armorWearTasks.values()) {
            if (wear.task != null) wear.task.cancel();
        }
        armorWearTasks.clear();
        for (BukkitTask task : expiryTasks.values()) task.cancel();
        expiryTasks.clear();
        savePending();
    }

    private static final class PendingArmorWear {
        private final ItemStack[] baselineArmor;
        private int wearPoints;
        private BukkitTask task;

        private PendingArmorWear(ItemStack[] baselineArmor) {
            this.baselineArmor = baselineArmor == null ? new ItemStack[4] : baselineArmor;
        }
    }

    private static final class PendingLogger {
        private final UUID playerId;
        private final String playerName;
        private UUID zombieId;
        private final Location location;
        private Location lastLocation;
        private final String worldName;
        private final ItemStack[] contents;
        private ItemStack[] armor;
        private final int heldSlot;
        private double health;
        private double maxHealth;
        private final List<PotionEffect> effects;
        private final double combatDurationSeconds;
        private long expiresAt;
        private boolean deathPending;
        private PendingLogger(UUID playerId, String playerName, UUID zombieId, Location location,
                Location lastLocation, String worldName, ItemStack[] contents, ItemStack[] armor,
                int heldSlot, double health, double maxHealth, List<PotionEffect> effects,
                double combatDurationSeconds, long expiresAt, boolean deathPending) {
            this.playerId = playerId;
            this.playerName = playerName;
            this.zombieId = zombieId;
            this.location = location == null ? null : location.clone();
            this.lastLocation = lastLocation == null ? null : lastLocation.clone();
            this.worldName = worldName;
            this.contents = contents;
            this.armor = armor;
            this.heldSlot = heldSlot;
            this.health = health;
            this.maxHealth = maxHealth;
            this.effects = effects == null ? new ArrayList<PotionEffect>() : new ArrayList<>(effects);
            this.combatDurationSeconds = Math.max(1.0D, combatDurationSeconds);
            this.expiresAt = expiresAt;
            this.deathPending = deathPending;
        }
    }
}
