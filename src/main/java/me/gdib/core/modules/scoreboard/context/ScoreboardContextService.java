package me.gdib.core.modules.scoreboard.context;

import java.util.Objects;
import java.util.function.Consumer;

import org.bukkit.entity.Player;

/**
 * Public integration API for other gdibCore modules to switch a player's
 * sidebar context.
 */
public final class ScoreboardContextService {

	private final ScoreboardContextManager manager;
	private final Consumer<Player> refresh;

	public ScoreboardContextService(ScoreboardContextManager manager, Consumer<Player> refresh) {
		this.manager = Objects.requireNonNull(manager, "Context manager cannot be null");
		this.refresh = Objects.requireNonNull(refresh, "Refresh callback cannot be null");
	}

	public void activate(Player player, ScoreboardContext context) {
		if (player == null || !player.isOnline()) {
			return;
		}
		manager.activate(player.getUniqueId(), context);
		refresh.accept(player);
	}

	public void deactivate(Player player, ScoreboardContext context) {
		if (player == null) {
			return;
		}
		manager.deactivate(player.getUniqueId(), context);
		if (player.isOnline()) {
			refresh.accept(player);
		}
	}

	/** Immediately re-resolves the player's currently effective scoreboard. */
	public void refresh(Player player) {
		if (player != null && player.isOnline()) {
			refresh.accept(player);
		}
	}

	public boolean hasContext(Player player, ScoreboardContext context) {
		return player != null && manager.hasContext(player.getUniqueId(), context);
	}
}
