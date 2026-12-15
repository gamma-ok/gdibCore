package me.gdib.core.modules.staffmode.service;

import java.util.UUID;
import org.bukkit.entity.Player;

/** Minimal staff-chat operations consumed by StaffMode components. */
public interface StaffChatBridge {
    boolean isEnabled(Player player);

    void send(Player sender, String message);

    void remove(UUID playerId);
}
