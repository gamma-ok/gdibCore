package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.presentation.TabDisplayNameResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPlayerInfoSynchronizer implements TabPresentationSynchronizer {

	private final V1_8_R3TabPlayerInfoManager playerInfoManager;
	private final TabDisplayNameResolver displayNameResolver;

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

		// Limpiar referencias a jugadores desconectados.
		Map<UUID, String> registered = playerInfoManager.getRegisteredNames(viewerId);

		for (UUID targetId : registered.keySet()) {
			Player target = Bukkit.getPlayer(targetId);

			if (target == null || !target.isOnline()) {
				playerInfoManager.forgetTarget(targetId);
			}
		}

		// Actualizar la presentación de cada jugador visible.
		for (Player target : Bukkit.getOnlinePlayers()) {
			synchronizeTarget(viewer, target);
		}
	}

	private void synchronizeTarget(Player viewer, Player target) {

		String displayName = displayNameResolver.resolve(target);

		// Sin personalización, restaurar el nombre original
		// únicamente si anteriormente se había registrado.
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
		playerInfoManager.forget(viewerId);
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("PlayerInfo synchronization must run on the main thread.");
		}
	}
}
