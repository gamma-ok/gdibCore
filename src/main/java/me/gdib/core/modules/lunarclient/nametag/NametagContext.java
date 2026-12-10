package me.gdib.core.modules.lunarclient.nametag;

import java.util.Objects;
import org.bukkit.entity.Player;

/** The target whose nametag is rendered and the viewer receiving it. */
public final class NametagContext {
	private final Player target;
	private final Player viewer;

	public NametagContext(Player target, Player viewer) {
		this.target = Objects.requireNonNull(target, "Target cannot be null");
		this.viewer = Objects.requireNonNull(viewer, "Viewer cannot be null");
	}

	public Player getTarget() {
		return target;
	}

	public Player getViewer() {
		return viewer;
	}
}
