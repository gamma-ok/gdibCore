package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.presentation.TabDisplayNameResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPlayerInfoSynchronizer implements TabPresentationSynchronizer {

	private final V1_8_R3TabPlayerInfoManager playerInfoManager;
	private final TabDisplayNameResolver displayNameResolver;

	/**
	 * Players whose join process has not yet completed.
	 */
	private final Set<UUID> joining = new HashSet<>();

	public V1_8_R3TabPlayerInfoSynchronizer(V1_8_R3TabPlayerInfoManager playerInfoManager,
			TabDisplayNameResolver displayNameResolver) {

		this.playerInfoManager = Objects.requireNonNull(playerInfoManager, "playerInfoManager");

		this.displayNameResolver = Objects.requireNonNull(displayNameResolver, "displayNameResolver");
	}

	@Override
	public void synchronize() {
		ensureMainThread();

		for (Player viewer : Bukkit.getOnlinePlayers()) {
			synchronize(viewer);
		}
	}

	@Override
	public void synchronize(Player viewer) {
		ensureMainThread();
		Objects.requireNonNull(viewer, "viewer");

		if (!viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		// Wait until the viewer's player list has been initialized.
		if (joining.contains(viewerId)) {
			return;
		}

		// Remove references to disconnected players.
		Map<UUID, String> registered = playerInfoManager.getRegisteredNames(viewerId);

		for (UUID targetId : registered.keySet()) {
			Player target = Bukkit.getPlayer(targetId);

			if (target == null || !target.isOnline()) {
				playerInfoManager.forgetTarget(targetId);
			}
		}

		// Synchronize the display name of every online player.
		for (Player target : Bukkit.getOnlinePlayers()) {
			synchronizeTarget(viewer, target);
		}
	}

	private void synchronizeTarget(Player viewer, Player target) {

		// Wait until the target's ADD_PLAYER entry exists.
		if (joining.contains(target.getUniqueId())) {
			return;
		}

		String displayName = displayNameResolver.resolve(target);

		// Restore the original name if no custom presentation is configured.
		if (displayName == null) {
			if (playerInfoManager.isRegistered(viewer.getUniqueId(), target.getUniqueId())) {

				playerInfoManager.restoreDisplayName(viewer, target);
			}

			return;
		}

		playerInfoManager.updateDisplayName(viewer, target, displayName);
	}

	@Override
	public void clear(Player viewer) {
		ensureMainThread();
		Objects.requireNonNull(viewer, "viewer");

		playerInfoManager.clear(viewer);
	}

	@Override
	public void forget(UUID viewerId) {
		ensureMainThread();
		Objects.requireNonNull(viewerId, "viewerId");

		joining.remove(viewerId);
		playerInfoManager.forget(viewerId);
	}

	@Override
	public void markJoining(UUID playerId) {
		ensureMainThread();
		Objects.requireNonNull(playerId, "playerId");

		playerInfoManager.forget(playerId);
		playerInfoManager.forgetTarget(playerId);

		joining.add(playerId);
	}

	@Override
	public void completeJoin(UUID playerId) {
		ensureMainThread();
		Objects.requireNonNull(playerId, "playerId");

		joining.remove(playerId);
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("PlayerInfo synchronization must run on the main thread.");
		}
	}
}
