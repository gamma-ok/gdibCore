package me.gdib.core.modules.tab.belowname;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.HashMap;
import java.util.Map;

import org.bukkit.entity.Player;

import me.gdib.core.common.player.PlayerManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.belowname.config.BelowNameObjectiveConfig;
import me.gdib.core.modules.tab.belowname.packet.v1_8_R3.V1_8_R3BelowNamePacketAdapter;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;

public final class BelowNameObjectiveManager {

	private static final String HEALTH_PLACEHOLDER = "%health%";

	private final BelowNameObjectiveConfig config;
	private final V1_8_R3BelowNamePacketAdapter packetAdapter;
	private final TabPlaceholderService placeholderService;
	private final TextFormatter textFormatter;
	private final PlayerManager playerManager;

	private final Set<UUID> registeredViewers = new HashSet<>();
	private final Map<UUID, Set<String>> registeredScores = new HashMap<>();

	public BelowNameObjectiveManager(BelowNameObjectiveConfig config, V1_8_R3BelowNamePacketAdapter packetAdapter,
			TabPlaceholderService placeholderService, TextFormatter textFormatter, PlayerManager playerManager) {

		this.config = Objects.requireNonNull(config, "BelowNameObjectiveConfig cannot be null");

		this.packetAdapter = Objects.requireNonNull(packetAdapter, "Packet adapter cannot be null");

		this.placeholderService = Objects.requireNonNull(placeholderService, "TabPlaceholderService cannot be null");

		this.textFormatter = Objects.requireNonNull(textFormatter, "TextFormatter cannot be null");

		this.playerManager = Objects.requireNonNull(playerManager, "PlayerManager cannot be null");
	}

	/**
	 * Initializes the objective for all online players.
	 */
	public void initialize() {

		if (!config.isEnabled()) {
			return;
		}

		for (Player viewer : playerManager.getOnlinePlayers()) {

			if (viewer != null && viewer.isOnline()) {
				registerViewer(viewer);
			}
		}

		updateAll();
	}

	/**
	 * Registers the objective for a viewer.
	 */
	public void registerViewer(Player viewer) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		if (!config.isEnabled() || !viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		if (!registeredViewers.add(viewerId)) {
			return;
		}

		String displayName = resolveDisplayName(viewer);

		registeredScores.put(viewerId, new HashSet<>());

		packetAdapter.register(viewer, displayName);

		updateViewer(viewer);
	}

	/**
	 * Updates the scores of all online players for a viewer.
	 */
	public void updateViewer(Player viewer) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		if (!config.isEnabled() || !viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		if (!registeredViewers.contains(viewerId)) {
			registerViewer(viewer);
			return;
		}

		Set<String> previousScores = registeredScores.computeIfAbsent(viewerId, key -> new HashSet<>());

		Set<String> currentScores = new HashSet<>();

		for (Player target : playerManager.getOnlinePlayers()) {

			if (target == null || !target.isOnline()) {
				continue;
			}

			String targetName = target.getName();

			currentScores.add(targetName);

			packetAdapter.updateScore(viewer, targetName, getHealthPoints(target));
		}

		// Remove entries belonging to players who are no longer online.
		for (String previousName : new HashSet<>(previousScores)) {

			if (!currentScores.contains(previousName)) {
				packetAdapter.removeScore(viewer, previousName);
			}
		}

		previousScores.clear();
		previousScores.addAll(currentScores);
	}

	/**
	 * Updates all viewers.
	 */
	public void updateAll() {

		if (!config.isEnabled()) {
			return;
		}

		for (Player viewer : playerManager.getOnlinePlayers()) {

			if (viewer != null && viewer.isOnline()) {
				updateViewer(viewer);
			}
		}
	}

	/**
	 * Updates the health score of a target for every viewer.
	 */
	public void updatePlayer(Player target) {

		Objects.requireNonNull(target, "Target player cannot be null");

		if (!config.isEnabled() || !target.isOnline()) {
			return;
		}

		int health = getHealthPoints(target);

		for (Player viewer : playerManager.getOnlinePlayers()) {

			if (viewer == null || !viewer.isOnline()) {
				continue;
			}

			if (!registeredViewers.contains(viewer.getUniqueId())) {
				registerViewer(viewer);
				continue;
			}

			packetAdapter.updateScore(viewer, target.getName(), health);

			registeredScores.computeIfAbsent(viewer.getUniqueId(), key -> new HashSet<>()).add(target.getName());
		}
	}

	/**
	 * Unregisters the objective for a viewer.
	 */
	public void unregisterViewer(Player viewer) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		UUID viewerId = viewer.getUniqueId();

		registeredViewers.remove(viewerId);
		registeredScores.remove(viewerId);

		packetAdapter.unregister(viewer);
	}

	/**
	 * Removes all registered objectives.
	 */
	public void shutdown() {

		packetAdapter.clear();

		registeredViewers.clear();
		registeredScores.clear();
	}

	/** Returns whether the configured below-name objective is active. */
	public boolean isEnabled() {
		return config.isEnabled();
	}

	/** Hides the native objective for Lunar viewers; Lunar renders its value as a nametag line. */
	public void hideForViewer(Player viewer) {
		if (config.isEnabled()) packetAdapter.hideForViewer(viewer);
	}

	/** Restores the native objective when a viewer stops using the Lunar override. */
	public void showForViewer(Player viewer) {
		if (config.isEnabled()) packetAdapter.showForViewer(viewer);
	}

	/** Resolves the configured health line for a target, preserving its configured colors and placeholders. */
	public String resolveHealthLine(Player target) {
		if (!config.isEnabled() || target == null) return null;
		String line = config.getValue();
		line = line.replace(HEALTH_PLACEHOLDER, Integer.toString(getHealthPoints(target)));
		line = placeholderService.parse(target, line);
		return textFormatter.colorize(line);
	}

	private String resolveDisplayName(Player viewer) {

		String displayName = config.getValue();

		displayName = displayName.replace(HEALTH_PLACEHOLDER, "");

		displayName = placeholderService.parse(viewer, displayName);

		return textFormatter.colorize(displayName);
	}

	private int getHealthPoints(Player player) {

		return (int) Math.round(player.getHealth());
	}
}
