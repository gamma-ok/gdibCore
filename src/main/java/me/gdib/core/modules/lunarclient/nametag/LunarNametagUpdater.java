package me.gdib.core.modules.lunarclient.nametag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import me.gdib.core.modules.lunarclient.integration.ApolloIntegration;
import me.gdib.core.modules.tab.belowname.BelowNameObjectiveManager;

/**
 * Refreshes target nametags for each Lunar viewer. Unchanged output is cached
 * to avoid redundant Apollo updates.
 */
public final class LunarNametagUpdater implements Runnable {
	private final ApolloIntegration apollo;
	private final LunarNametagFormatter formatter;
	private final List<NametagLine> lines;
	private final BelowNameObjectiveManager belowNameObjective;
	private final Set<java.util.UUID> hiddenBelowNameViewers = new HashSet<>();
	private final Map<String, List<String>> lastRendered = new HashMap<>();

	public LunarNametagUpdater(ApolloIntegration apollo, LunarNametagFormatter formatter, List<NametagLine> lines,
			BelowNameObjectiveManager belowNameObjective) {
		this.apollo = apollo;
		this.formatter = formatter;
		this.lines = lines;
		this.belowNameObjective = belowNameObjective;
	}

	@Override
	public void run() {
		List<Player> targets = new ArrayList<>(Bukkit.getOnlinePlayers());
		List<Viewer> viewers = new ArrayList<>();
		Set<java.util.UUID> activeViewerIds = new HashSet<>();
		for (Player player : targets) {
			Object apolloPlayer = apollo.getApolloPlayer(player.getUniqueId());
			if (apolloPlayer != null) {
				activeViewerIds.add(player.getUniqueId());
				viewers.add(new Viewer(player, apolloPlayer));
				if (belowNameObjective != null && belowNameObjective.isEnabled()
						&& hiddenBelowNameViewers.add(player.getUniqueId())) {
					belowNameObjective.hideForViewer(player);
				}
			}
		}

		Set<String> activeKeys = new HashSet<>();
		for (Viewer viewer : viewers) {
			for (Player target : targets) {
				if (!target.isOnline())
					continue;
				List<String> rendered = target.hasPotionEffect(PotionEffectType.INVISIBILITY)
						? java.util.Collections.emptyList() : formatter.format(target, viewer.player, lines);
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
		hiddenBelowNameViewers.retainAll(activeViewerIds);
	}

	public void resetAll() {
		lastRendered.clear();
		List<Player> targets = new ArrayList<>(Bukkit.getOnlinePlayers());
		for (Player viewer : targets) {
			Object apolloPlayer = apollo.getApolloPlayer(viewer.getUniqueId());
			if (apolloPlayer != null) {
				for (Player target : targets)
					apollo.reset(target, apolloPlayer);
			}
			if (belowNameObjective != null && hiddenBelowNameViewers.remove(viewer.getUniqueId())) {
				belowNameObjective.showForViewer(viewer);
			}
		}
		hiddenBelowNameViewers.clear();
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
