package me.gdib.core.modules.tab.belowname.packet.v1_8_R3;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.lang.reflect.Field;

import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.entity.Player;

import net.minecraft.server.v1_8_R3.IScoreboardCriteria;
import net.minecraft.server.v1_8_R3.PacketPlayOutScoreboardDisplayObjective;
import net.minecraft.server.v1_8_R3.PacketPlayOutScoreboardObjective;
import net.minecraft.server.v1_8_R3.PacketPlayOutScoreboardScore;
import net.minecraft.server.v1_8_R3.Scoreboard;
import net.minecraft.server.v1_8_R3.ScoreboardObjective;

public final class V1_8_R3BelowNamePacketAdapter {

	private static final String OBJECTIVE_NAME = "gdibHealth";

	private static final int BELOW_NAME_SLOT = 2;

	private final Map<UUID, ScoreboardObjective> objectives = new HashMap<>();

	private final Map<UUID, Scoreboard> scoreboards = new HashMap<>();

	/**
	 * Creates and displays the BelowName objective for a viewer.
	 */
	public void register(Player viewer, String displayName) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");
		Objects.requireNonNull(displayName, "Display name cannot be null");

		ensureMainThread();

		if (!viewer.isOnline()) {
			return;
		}

		// Remove an existing objective before registering another one.
		unregister(viewer);

		Scoreboard scoreboard = new Scoreboard();

		ScoreboardObjective objective = scoreboard.registerObjective(OBJECTIVE_NAME, IScoreboardCriteria.b);

		objective.setDisplayName(displayName);

		objectives.put(viewer.getUniqueId(), objective);
		scoreboards.put(viewer.getUniqueId(), scoreboard);

		sendPacket(viewer, new PacketPlayOutScoreboardObjective(objective, 0));

		sendPacket(viewer, new PacketPlayOutScoreboardDisplayObjective(BELOW_NAME_SLOT, objective));
	}

	/** Hides the below-name objective for a viewer without removing its scores. */
	public void hideForViewer(Player viewer) {
		Objects.requireNonNull(viewer, "Viewer cannot be null");
		ensureMainThread();
		if (!viewer.isOnline()) return;
		ScoreboardObjective objective = objectives.get(viewer.getUniqueId());
		if (objective != null) {
			sendPacket(viewer, new PacketPlayOutScoreboardDisplayObjective(BELOW_NAME_SLOT, null));
		}
	}

	/** Restores the below-name objective for a viewer. */
	public void showForViewer(Player viewer) {
		Objects.requireNonNull(viewer, "Viewer cannot be null");
		ensureMainThread();
		if (!viewer.isOnline()) return;
		ScoreboardObjective objective = objectives.get(viewer.getUniqueId());
		if (objective != null) {
			sendPacket(viewer, new PacketPlayOutScoreboardDisplayObjective(BELOW_NAME_SLOT, objective));
		}
	}

	/**
	 * Updates the score displayed below a target player's name for a specific
	 * viewer.
	 */
	public void updateScore(Player viewer, String targetName, int score) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");
		Objects.requireNonNull(targetName, "Target name cannot be null");

		ensureMainThread();

		if (!viewer.isOnline()) {
			return;
		}

		ScoreboardObjective objective = objectives.get(viewer.getUniqueId());

		if (objective == null) {
			return;
		}

		PacketPlayOutScoreboardScore packet = new PacketPlayOutScoreboardScore(targetName, objective);

		try {
			Field scoreField = PacketPlayOutScoreboardScore.class.getDeclaredField("c");

			scoreField.setAccessible(true);
			scoreField.setInt(packet, score);

			Field actionField = PacketPlayOutScoreboardScore.class.getDeclaredField("d");

			actionField.setAccessible(true);

			actionField.set(packet, PacketPlayOutScoreboardScore.EnumScoreboardAction.CHANGE);

		} catch (ReflectiveOperationException exception) {

			throw new IllegalStateException("Could not construct the BelowName score packet", exception);
		}

		sendPacket(viewer, packet);
	}

	/**
	 * Removes the BelowName objective from a viewer.
	 */
	public void unregister(Player viewer) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		ensureMainThread();

		ScoreboardObjective objective = objectives.remove(viewer.getUniqueId());

		scoreboards.remove(viewer.getUniqueId());

		if (objective == null || !viewer.isOnline()) {
			return;
		}

		sendPacket(viewer, new PacketPlayOutScoreboardObjective(objective, 1));
	}

	/**
	 * Removes all stored objective references.
	 */
	public void clear() {

		ensureMainThread();

		for (UUID viewerId : objectives.keySet().toArray(new UUID[0])) {

			Player viewer = Bukkit.getPlayer(viewerId);

			if (viewer != null && viewer.isOnline()) {
				unregister(viewer);
			} else {
				objectives.remove(viewerId);
				scoreboards.remove(viewerId);
			}
		}
	}

	private void sendPacket(Player player, Object packet) {

		((CraftPlayer) player).getHandle().playerConnection.sendPacket((net.minecraft.server.v1_8_R3.Packet<?>) packet);
	}

	private void ensureMainThread() {

		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("BelowName packets must be sent from the main thread");
		}
	}

	/**
	 * Removes a player's score from a viewer's BelowName objective.
	 */
	public void removeScore(Player viewer, String targetName) {

		Objects.requireNonNull(viewer, "Viewer cannot be null");
		Objects.requireNonNull(targetName, "Target name cannot be null");

		ensureMainThread();

		if (!viewer.isOnline()) {
			return;
		}

		ScoreboardObjective objective = objectives.get(viewer.getUniqueId());

		if (objective == null) {
			return;
		}

		PacketPlayOutScoreboardScore packet = new PacketPlayOutScoreboardScore(targetName, objective);

		try {
			Field actionField = PacketPlayOutScoreboardScore.class.getDeclaredField("d");

			actionField.setAccessible(true);

			actionField.set(packet, PacketPlayOutScoreboardScore.EnumScoreboardAction.REMOVE);

		} catch (ReflectiveOperationException exception) {

			throw new IllegalStateException("Could not construct the BelowName score removal packet", exception);
		}

		sendPacket(viewer, packet);
	}
}
