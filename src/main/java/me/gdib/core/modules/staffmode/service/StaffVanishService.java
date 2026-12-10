package me.gdib.core.modules.staffmode.service;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.scoreboard.context.ScoreboardContextService;
import me.gdib.core.modules.tab.layout.TabLayoutUpdater;
import java.util.Collections;

public final class StaffVanishService {
	private final Set<UUID> vanished = new HashSet<>();
	private final Map<UUID, Set<UUID>> hiddenViewers = new HashMap<>();
	private final StaffItemManager items;
	private final MessageManager messages;
	private final ScoreboardContextService scoreboards;
	private final TabLayoutUpdater tabLayoutUpdater;

	public StaffVanishService(StaffItemManager items, MessageManager messages) {
		this(items, messages, null, null);
	}

	public StaffVanishService(StaffItemManager items, MessageManager messages,
			ScoreboardContextService scoreboards) {
		this(items, messages, scoreboards, null);
	}

	public StaffVanishService(StaffItemManager items, MessageManager messages,
			ScoreboardContextService scoreboards, TabLayoutUpdater tabLayoutUpdater) {
		this.items = items;
		this.messages = messages;
		this.scoreboards = scoreboards;
		this.tabLayoutUpdater = tabLayoutUpdater;
	}

	public boolean isVanished(Player p) {
		return p != null && vanished.contains(p.getUniqueId());
	}

	public boolean setVanished(Player player, boolean state, boolean notify) {
		if (player == null)
			return false;
		UUID id = player.getUniqueId();
		boolean changed = state ? vanished.add(id) : vanished.remove(id);
		if (!changed)
			return false;
		if (state) {
			Set<UUID> hidden = new HashSet<>();
			for (Player viewer : Bukkit.getOnlinePlayers()) {
				if (viewer.equals(player) || viewer.hasPermission("gdib.staff") || !canSee(viewer, player))
					continue;
				viewer.hidePlayer(player);
				hidden.add(viewer.getUniqueId());
			}
			hiddenViewers.put(id, hidden);
		} else {
			Set<UUID> hidden = hiddenViewers.remove(id);
			if (hidden != null)
				for (UUID viewerId : hidden) {
					Player viewer = Bukkit.getPlayer(viewerId);
					if (viewer != null)
						viewer.showPlayer(player);
				}
		}
		items.updateVanishItem(player, state);
		if (notify)
			messages.send(player, state ? "vanish.enabled" : "vanish.disabled", Collections.<String, String>emptyMap());
		if (scoreboards != null)
			scoreboards.refresh(player);

		// Rebuild each viewer's layout immediately after visibility changes.
		if (tabLayoutUpdater != null)
			tabLayoutUpdater.updateAll();

		return true;
	}

	public void applyToJoining(Player joining) {
		for (UUID id : new HashSet<>(vanished)) {
			Player hidden = Bukkit.getPlayer(id);
			if (hidden != null && !joining.equals(hidden) && !joining.hasPermission("gdib.staff")
					&& canSee(joining, hidden)) {
				joining.hidePlayer(hidden);
				hiddenViewers.computeIfAbsent(id, k -> new HashSet<>()).add(joining.getUniqueId());
			}
		}
	}

	public void refreshVisibility(Player player) {
		if (!isVanished(player))
			return;
		UUID uuid = player.getUniqueId();
		Set<UUID> hidden = hiddenViewers.computeIfAbsent(uuid, k -> new HashSet<>());
		for (Player viewer : Bukkit.getOnlinePlayers())
			if (!viewer.equals(player) && !viewer.hasPermission("gdib.staff") && canSee(viewer, player)) {
				viewer.hidePlayer(player);
				hidden.add(viewer.getUniqueId());
			}
	}

	private boolean canSee(Player viewer, Player target) {
		try {
			return (Boolean) viewer.getClass().getMethod("canSee", Player.class).invoke(viewer, target);
		} catch (Exception ignored) {
			return true;
		}
	}

	public void clear() {
		for (UUID id : new HashSet<>(vanished)) {
			Player hidden = Bukkit.getPlayer(id);
			Set<UUID> viewers = hiddenViewers.remove(id);
			if (hidden != null && viewers != null)
				for (UUID viewerId : viewers) {
					Player viewer = Bukkit.getPlayer(viewerId);
					if (viewer != null)
						viewer.showPlayer(hidden);
				}
		}
		vanished.clear();
		hiddenViewers.clear();

		if (tabLayoutUpdater != null)
			tabLayoutUpdater.updateAll();
	}
}
