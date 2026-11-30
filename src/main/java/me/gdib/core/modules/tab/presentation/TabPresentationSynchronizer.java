package me.gdib.core.modules.tab.presentation;

import java.util.UUID;

import org.bukkit.entity.Player;

public interface TabPresentationSynchronizer {

    /**
     * Synchronizes presentation for all online viewers.
     */
    void synchronize();

    /**
     * Synchronizes presentation for one viewer.
     */
    void synchronize(Player viewer);

    /**
     * Removes presentation teams while the viewer is online.
     */
    void clear(Player viewer);

    /**
     * Releases local state after a viewer disconnects.
     */
    void forget(UUID viewerId);
}
