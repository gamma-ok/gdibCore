package me.gdib.core.modules.combat.restriction;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.combat.config.CombatConfig;
import me.gdib.core.modules.combat.api.CombatService;

/** Applies the configured command allow-list or block-list while a player is tagged. */
public final class CombatCommandRestriction implements Listener {

    private final CombatConfig config;
    private final CombatService combat;
    private final MessageManager messages;
    private final CommandMap commandMap;

    public CombatCommandRestriction(CombatConfig config, CombatService combat, MessageManager messages) {
        if (config == null || combat == null || messages == null) {
            throw new IllegalArgumentException("Combat command restriction dependencies cannot be null");
        }
        this.config = config;
        this.combat = combat;
        this.messages = messages;
        this.commandMap = resolveCommandMap();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!combat.isInCombat(player)) return;
        if (player.hasPermission("gdib.combat.bypass.commands")) return;

        String label = extractLabel(event.getMessage());
        if (label.isEmpty()) return;

        // The Combat command must remain available for status checks and permission-protected staff resets.
        Set<String> candidates = resolveCandidates(label);
        if (candidates.contains("combat")) return;

        boolean listed = candidates.stream().anyMatch(config.getCommandList()::contains);
        boolean blocked = config.isBlockAllCommands() ? !listed : listed;
        if (!blocked) return;

        event.setCancelled(true);
        messages.send(player, "combat.command-blocked", Collections.emptyMap());
    }

    private Set<String> resolveCandidates(String label) {
        Set<String> candidates = new LinkedHashSet<>();
        String normalized = normalize(label);
        if (normalized.isEmpty()) return candidates;
        candidates.add(normalized);

        if (commandMap != null) {
            Command command = commandMap.getCommand(label);
            if (command == null) command = commandMap.getCommand(normalized);
            if (command != null) {
                addCandidate(candidates, command.getName());
                for (String alias : command.getAliases()) addCandidate(candidates, alias);
            }
        }
        return candidates;
    }

    private void addCandidate(Set<String> candidates, String value) {
        String normalized = normalize(value);
        if (!normalized.isEmpty()) candidates.add(normalized);
    }

    private String extractLabel(String message) {
        if (message == null) return "";
        String commandLine = message.trim();
        while (commandLine.startsWith("/")) commandLine = commandLine.substring(1);
        if (commandLine.isEmpty()) return "";
        int separator = commandLine.indexOf(' ');
        return separator >= 0 ? commandLine.substring(0, separator) : commandLine;
    }

    private String normalize(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        int namespace = normalized.lastIndexOf(':');
        if (namespace >= 0) normalized = normalized.substring(namespace + 1);
        return normalized;
    }

    private CommandMap resolveCommandMap() {
        try {
            Method method = Bukkit.getServer().getClass().getMethod("getCommandMap");
            Object result = method.invoke(Bukkit.getServer());
            return result instanceof CommandMap ? (CommandMap) result : null;
        } catch (ReflectiveOperationException | SecurityException exception) {
            // Raw labels and explicitly configured aliases still work if the server hides its command map.
            return null;
        }
    }
}
