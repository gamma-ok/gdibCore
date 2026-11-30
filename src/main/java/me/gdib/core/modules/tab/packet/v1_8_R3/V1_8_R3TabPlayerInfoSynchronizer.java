package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationProperties;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPlayerInfoSynchronizer implements TabPresentationSynchronizer {

	private final V1_8_R3TabPlayerInfoManager playerInfoManager;
	private final TabPresentationGroupResolver groupResolver;
	private final TextFormatter textFormatter;

	public V1_8_R3TabPlayerInfoSynchronizer(V1_8_R3TabPlayerInfoManager playerInfoManager,
			TabPresentationGroupResolver groupResolver, TextFormatter textFormatter) {

		this.playerInfoManager = Objects.requireNonNull(playerInfoManager, "playerInfoManager");

		this.groupResolver = Objects.requireNonNull(groupResolver, "groupResolver");

		this.textFormatter = Objects.requireNonNull(textFormatter, "textFormatter");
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

		// Limpiar referencias a jugadores que ya no están conectados.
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
		TabPresentationProperties properties = groupResolver.resolveProperties(target);

		String tabPrefix = properties.getTabPrefix();
		String tabSuffix = properties.getTabSuffix();
		String customTabName = properties.getCustomTabName();

		boolean hasCustomPresentation = tabPrefix != null || tabSuffix != null || customTabName != null;

		// Si no hay personalización, restaurar el nombre original
		// únicamente cuando existía una personalización anterior.
		if (!hasCustomPresentation) {
			if (playerInfoManager.isRegistered(viewer.getUniqueId(), target.getUniqueId())) {

				playerInfoManager.restoreDisplayName(viewer, target);
			}

			return;
		}

		String displayName = (tabPrefix != null ? tabPrefix : "")
				+ (customTabName != null && !customTabName.isEmpty()
				        ? customTabName
				                : target.getName()) + (tabSuffix != null ? tabSuffix : "");

		displayName = textFormatter.format(displayName);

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
