package me.gdib.core.modules.combat.config;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Immutable, validated settings used by the Combat module. */
public final class CombatConfig {

    private final boolean tagPlayers;
    private final boolean tagMobs;
    private final boolean tagPotions;
    private final boolean selfBow;
    private final boolean selfEnderPearl;
    private final boolean selfSnowball;
    private final boolean selfEgg;
    private final boolean selfRod;
    private final boolean killOnQuit;
    private final boolean removeCombatOnKill;
    private final int combatLogDespawnAfter;
    private final String combatLogCustomName;
    private final boolean blockAllCommands;
    private final boolean flightEnabled;
    private final boolean fallDamageProtection;
    private final boolean restoreFlightAfterCombat;
    private final Set<String> commandList;

    private CombatConfig(boolean tagPlayers, boolean tagMobs, boolean tagPotions, boolean selfBow,
            boolean selfEnderPearl, boolean selfSnowball, boolean selfEgg, boolean blockAllCommands,
            boolean flightEnabled, boolean fallDamageProtection, boolean restoreFlightAfterCombat, boolean selfRod, boolean killOnQuit,
            int combatLogDespawnAfter, String combatLogCustomName, Set<String> commandList,
            boolean removeCombatOnKill) {
        this.tagPlayers = tagPlayers;
        this.tagMobs = tagMobs;
        this.tagPotions = tagPotions;
        this.selfBow = selfBow;
        this.selfEnderPearl = selfEnderPearl;
        this.selfSnowball = selfSnowball;
        this.selfEgg = selfEgg;
        this.selfRod = selfRod;
        this.killOnQuit = killOnQuit;
        this.removeCombatOnKill = removeCombatOnKill;
        this.combatLogDespawnAfter = Math.max(1, combatLogDespawnAfter);
        this.combatLogCustomName = combatLogCustomName == null ? "&c<player> &7(Combat Logger)" : combatLogCustomName;
        this.blockAllCommands = blockAllCommands;
        this.flightEnabled = flightEnabled;
        this.fallDamageProtection = fallDamageProtection;
        this.restoreFlightAfterCombat = restoreFlightAfterCombat;
        this.commandList = Collections.unmodifiableSet(new LinkedHashSet<>(commandList));
    }

    public static CombatConfig load(FileConfiguration yaml) {
        Objects.requireNonNull(yaml, "Combat configuration cannot be null");
        ConfigurationSection root = yaml.getConfigurationSection("combat");
        if (root == null) throw new IllegalArgumentException("Missing required 'combat' section");

        ConfigurationSection tagging = root.getConfigurationSection("tagging");
        if (tagging == null) throw new IllegalArgumentException("Missing required 'combat.tagging' section");
        ConfigurationSection self = tagging.getConfigurationSection("self-inflicted");
        if (self == null) throw new IllegalArgumentException("Missing required 'combat.tagging.self-inflicted' section");

        ConfigurationSection commands = root.getConfigurationSection("commands");
        if (commands == null) throw new IllegalArgumentException("Missing required 'combat.commands' section");

        Set<String> normalizedCommands = new LinkedHashSet<>();
        for (String entry : commands.getStringList("list")) {
            String normalized = normalizeCommand(entry);
            if (!normalized.isEmpty()) normalizedCommands.add(normalized);
        }

        return new CombatConfig(
                tagging.getBoolean("players", true),
                tagging.getBoolean("mobs", true),
                tagging.getBoolean("potions", true),
                self.getBoolean("bow", true),
                self.getBoolean("enderpearl", true),
                self.getBoolean("snowball", true),
                self.getBoolean("egg", true),
                commands.getBoolean("block-all", true),
                root.getBoolean("flight.enabled", true),
                root.getBoolean("flight.fall-damage-protection", true),
                root.getBoolean("flight.restore-after-combat", true),
                self.getBoolean("rod", true),
                root.getBoolean("kill-on-quit.enabled", true),
                root.getInt("combat-log.despawn-after", 30),
                root.getString("combat-log.custom-name", "&c<player> &7(Combat Logger)"),
                normalizedCommands, root.getBoolean("kill.remove-combat-on-kill", false));
    }

    private static String normalizeCommand(String command) {
        if (command == null) return "";
        String normalized = command.trim().toLowerCase(Locale.ROOT);
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        int namespace = normalized.lastIndexOf(':');
        if (namespace >= 0) normalized = normalized.substring(namespace + 1);
        int whitespace = normalized.indexOf(' ');
        if (whitespace >= 0) normalized = normalized.substring(0, whitespace);
        return normalized;
    }

    public boolean isTagPlayers() { return tagPlayers; }
    public boolean isTagMobs() { return tagMobs; }
    public boolean isTagPotions() { return tagPotions; }
    public boolean isSelfSnowballEnabled() { return selfSnowball; }
    public boolean isSelfEggEnabled() { return selfEgg; }
    public boolean isSelfRodEnabled() { return selfRod; }
    public boolean isKillOnQuitEnabled() { return killOnQuit; }
    public boolean isRemoveCombatOnKillEnabled() { return removeCombatOnKill; }
    public int getCombatLogDespawnAfter() { return combatLogDespawnAfter; }
    public String getCombatLogCustomName() { return combatLogCustomName; }
    public boolean isSelfBowEnabled() { return selfBow; }
    public boolean isSelfEnderPearlEnabled() { return selfEnderPearl; }
    public boolean isBlockAllCommands() { return blockAllCommands; }
    public boolean isFlightEnabled() { return flightEnabled; }
    public boolean isFallDamageProtectionEnabled() { return fallDamageProtection; }
    public boolean isRestoreFlightAfterCombatEnabled() { return restoreFlightAfterCombat; }
    public Set<String> getCommandList() { return commandList; }
}
