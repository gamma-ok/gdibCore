package me.gdib.core.modules.lunarclient.nametag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.gdib.core.modules.lunarclient.integration.ApolloIntegration;

/**
 * Refreshes target nametags for each Lunar viewer. Unchanged output is cached
 * to avoid redundant Apollo updates.
 */
public final class LunarNametagUpdater implements Runnable {
	private final ApolloIntegration apollo;
	private final LunarNametagFormatter formatter;
	private final List<NametagLine> lines;
	private final Map<String, List<String>> lastRendered = new HashMap<>();

	public LunarNametagUpdater(ApolloIntegration apollo, LunarNametagFormatter formatter, List<NametagLine> lines) {
		this.apollo = apollo;
		this.formatter = formatter;
		this.lines = lines;
	}

	@Override
	public void run() {
		List<Player> targets = new ArrayList<>(Bukkit.getOnlinePlayers());
		List<Viewer> viewers = new ArrayList<>();
		for (Player player : targets) {
			Object apolloPlayer = apollo.getApolloPlayer(player.getUniqueId());
			if (apolloPlayer != null)
				viewers.add(new Viewer(player, apolloPlayer));
		}

		Set<String> activeKeys = new HashSet<>();
		for (Viewer viewer : viewers) {
			for (Player target : targets) {
				if (!target.isOnline())
					continue;
				List<String> rendered = formatter.format(target, viewer.player, lines);
				boolean selfView = target.getUniqueId().equals(viewer.player.getUniqueId());
				String cacheKey = viewer.player.getUniqueId().toString() + ":" + target.getUniqueId().toString();
				activeKeys.add(cacheKey);
				List<String> previous = lastRendered.get(cacheKey);
				if (rendered.equals(previous))
					continue;
				apollo.override(target, viewer.apolloPlayer, rendered, selfView);
				lastRendered.put(cacheKey, new ArrayList<>(rendered));
			}
		}
		lastRendered.keySet().retainAll(activeKeys);
	}

	public void resetAll() {
		lastRendered.clear();
		List<Player> targets = new ArrayList<>(Bukkit.getOnlinePlayers());
		for (Player viewer : targets) {
			Object apolloPlayer = apollo.getApolloPlayer(viewer.getUniqueId());
			if (apolloPlayer == null)
				continue;
			for (Player target : targets)
				apollo.reset(target, apolloPlayer);
		}
	}

	private static final class Viewer {
		private final Player player;
		private final Object apolloPlayer;

		private Viewer(Player player, Object apolloPlayer) {
			this.player = player;
			this.apolloPlayer = apolloPlayer;
		}
	}
}
