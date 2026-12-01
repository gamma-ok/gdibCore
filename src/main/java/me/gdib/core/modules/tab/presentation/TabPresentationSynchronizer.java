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

	/**
	 * Marks a player whose join is still being processed.
	 *
	 * Implementations that depend on the client already knowing the player (for
	 * example PlayerInfo display names) must not send or cache anything for this
	 * player until {@link #completeJoin(UUID)} is called.
	 *
	 * The default implementation does nothing.
	 */
	default void markJoining(UUID playerId) {
	}

	/**
	 * Marks the end of a join started with {@link #markJoining(UUID)}.
	 *
	 * The default implementation does nothing.
	 */
	default void completeJoin(UUID playerId) {
	}
}