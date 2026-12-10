package me.gdib.core.modules.tab.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;
import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.SlotRange;

public final class TabPlayerGroupAutoAssignmentManager {

    private final TabLayoutManager layoutManager;
    private final TabPlayerGroupResolver groupResolver;

    public TabPlayerGroupAutoAssignmentManager(TabLayoutManager layoutManager,
            TabPlayerGroupResolver groupResolver) {
        this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");
        this.groupResolver = Objects.requireNonNull(groupResolver, "TabPlayerGroupResolver cannot be null");
    }

    /**
     * Calculates the TAB positions assigned to online players.
     *
     * All players are classified into their configured section before any
     * viewer-specific visibility filtering is applied. Visible players are then
     * compacted only inside the slot ranges of their original section.
     *
     * @param onlinePlayers online players
     * @return slot-to-player assignments
     */
    public Map<Integer, UUID> calculateAssignments(Collection<? extends Player> onlinePlayers) {
        return calculateAssignments(onlinePlayers, player -> true);
    }

    /**
     * Calculates viewer-specific assignments without allowing visibility changes
     * to affect a player's section membership.
     *
     * The order is intentional:
     * 1. Resolve every online player's configured section.
     * 2. Bucket players by that section.
     * 3. Apply the visibility predicate inside each bucket.
     * 4. Sort and compact the remaining players only within that section's ranges.
     *
     * @param onlinePlayers online players
     * @param visibleToViewer predicate indicating whether the viewer can see a player
     * @return slot-to-player assignments
     */
    public Map<Integer, UUID> calculateAssignments(Collection<? extends Player> onlinePlayers,
            Predicate<Player> visibleToViewer) {

        Objects.requireNonNull(onlinePlayers, "Online players cannot be null");
        Objects.requireNonNull(visibleToViewer, "Visibility predicate cannot be null");

        Map<Integer, UUID> result = new LinkedHashMap<>();

        if (!layoutManager.isEnabled()) {
            return Collections.unmodifiableMap(result);
        }

        // Keep one entry per UUID while preserving the incoming online-player order.
        Map<UUID, Player> uniquePlayers = new LinkedHashMap<>();
        for (Player player : onlinePlayers) {
            if (player != null && player.isOnline()) {
                uniquePlayers.putIfAbsent(player.getUniqueId(), player);
            }
        }

        // Resolve section membership BEFORE applying viewer-specific visibility.
        Map<PlayerSection, List<Player>> playersBySection = new LinkedHashMap<>();
        for (PlayerSection section : layoutManager.getPlayerSections()) {
            playersBySection.put(section, new ArrayList<>());
        }

        for (Player player : uniquePlayers.values()) {
            PlayerSection section = groupResolver.resolve(player);
            if (section != null) {
                List<Player> sectionPlayers = playersBySection.get(section);
                if (sectionPlayers != null) {
                    sectionPlayers.add(player);
                }
            }
        }

        // Compact each section independently. A hidden player is removed only
        // from their own section's visible sequence and cannot shift another group.
        for (PlayerSection section : layoutManager.getPlayerSections()) {

            List<Player> sectionPlayers = playersBySection.get(section);
            if (sectionPlayers == null || sectionPlayers.isEmpty()) {
                continue;
            }

            sectionPlayers.removeIf(player -> !visibleToViewer.test(player));
            if (sectionPlayers.isEmpty()) {
                continue;
            }

            sectionPlayers.sort(Comparator
                    .comparingInt((Player player) -> groupResolver.getLuckPermsWeight(player))
                    .reversed()
                    .thenComparing(player -> player.getUniqueId().toString()));

            for (Player player : sectionPlayers) {
                boolean assigned = false;

                for (SlotRange range : section.getRanges()) {
                    for (int slot = range.getStart(); slot <= range.getEnd(); slot++) {

                        if (!isValidSlot(slot) || layoutManager.isReservedSlot(slot) || result.containsKey(slot)) {
                            continue;
                        }

                        result.put(slot, player.getUniqueId());
                        assigned = true;
                        break;
                    }

                    if (assigned) {
                        break;
                    }
                }
            }
        }

        return Collections.unmodifiableMap(result);
    }

    private boolean isValidSlot(int slot) {
        return slot >= 1 && slot <= layoutManager.getSlotCount();
    }

    /**
     * Returns the number of online players without an assigned position.
     *
     * @param onlinePlayers online players
     * @return number of unassigned players
     */
    public int getUnassignedPlayerCount(Collection<? extends Player> onlinePlayers) {

        Objects.requireNonNull(onlinePlayers, "Online players cannot be null");

        int onlineCount = 0;
        for (Player player : onlinePlayers) {
            if (player != null && player.isOnline()) {
                onlineCount++;
            }
        }

        int assignedCount = calculateAssignments(onlinePlayers).size();
        return Math.max(0, onlineCount - assignedCount);
    }
}
