package me.gdib.core.utilities.service;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;

/** Runtime god-mode state. */
public final class GodState {
    private static final Set<UUID> ENABLED = ConcurrentHashMap.newKeySet();
    private GodState() {}
    public static boolean toggle(Player player) {
        if (player == null) return false;
        UUID id = player.getUniqueId();
        if (ENABLED.remove(id)) return false;
        ENABLED.add(id); return true;
    }
    public static boolean isGod(Player player) { return player != null && ENABLED.contains(player.getUniqueId()); }
    public static void clear() { ENABLED.clear(); }
}
