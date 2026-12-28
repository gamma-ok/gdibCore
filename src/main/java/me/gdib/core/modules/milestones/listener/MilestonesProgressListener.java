package me.gdib.core.modules.milestones.listener;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import me.gdib.core.modules.milestones.model.MilestoneScope;
import me.gdib.core.modules.milestones.service.MilestonesService;
import me.gdib.core.modules.statistics.model.PlayerStats;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.utilities.service.PlaytimeService;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.combat.AntiFarmingService;

/**
 * Bridges authoritative progression data from existing gdibCore services into
 * Milestones.
 */
public final class MilestonesProgressListener implements Listener {
	private final MilestonesService milestones;
	private final StatsService statistics;
	private final PlaytimeService playtime;
	private final ClanService clans;
	private final MessageManager messages;
	private final AntiFarmingService antiFarming;
	private final boolean clanKillstreak;
	private final boolean playerKills, playerLevels, playerKillstreak, playerPlaytime;

	public MilestonesProgressListener(MilestonesService milestones, StatsService statistics, PlaytimeService playtime,
			ClanService clans, MessageManager messages, org.bukkit.configuration.file.FileConfiguration config,
			AntiFarmingService antiFarming) {
		this.milestones = milestones;
		this.statistics = statistics;
		this.playtime = playtime;
		this.clans = clans;
		this.messages = messages;
		this.antiFarming = antiFarming;
		this.clanKillstreak = config.getBoolean("categories.clan.killstreak", false);
		playerKills = config.getBoolean("categories.player.kills", false);
		playerLevels = config.getBoolean("categories.player.levels", false);
		playerKillstreak = config.getBoolean("categories.player.killstreak", false);
		playerPlaytime = config.getBoolean("categories.player.playtime", false);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onDeath(PlayerDeathEvent event) {
		if (!antiFarming.isAllowed(event))
			return;
		Player victim = event.getEntity();
		Player killer = victim.getKiller();
		if (killer == null || killer.getUniqueId().equals(victim.getUniqueId()))
			return;
		UUID killerId = killer.getUniqueId();
		// Statistics and clan progression listeners update their authoritative records
		// during this event / their persistence completion. Read them on the next tick.
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
			synchronizePlayer(killerId);
			synchronizeClanKillstreak(killerId);
		}, 2L);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onJoin(PlayerJoinEvent event) {
		UUID id = event.getPlayer().getUniqueId();
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> synchronizePlayer(id),
				2L);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onQuit(PlayerQuitEvent event) {
		UUID id = event.getPlayer().getUniqueId();
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> synchronizePlayer(id),
				2L);
	}

	public void synchronizeOnlinePlaytime() {
		if (!ready() || !playerPlaytime || playtime == null || !playtime.isReady())
			return;
		for (Player player : Bukkit.getOnlinePlayers())
			synchronizePlaytime(player.getUniqueId());
	}

	/**
	 * Reconciles milestone progress immediately after an administrative statistics
	 * mutation.
	 */
	public void onStatisticsChanged(UUID id) {
		if (!ready() || id == null)
			return;
		synchronizePlayer(id);
		synchronizeClanKillstreak(id);
	}

	public void synchronizePlayer(UUID id) {
		if (!ready() || id == null || !statistics.isReady())
			return;
		PlayerStats stats = statistics.get(id);
		if (stats == null)
			return;
		if (playerKills)
			notifyPlayerUnlocks(id, "kills",
					milestones.synchronizeProgress(MilestoneScope.PLAYER, id, "kills", stats.getKills(), null));
		if (playerLevels)
			notifyPlayerUnlocks(id, "levels", milestones.synchronizeProgress(MilestoneScope.PLAYER, id, "levels",
					statistics.getLevel(stats).getLevel(), null));
		if (playerKillstreak)
			notifyPlayerUnlocks(id, "killstreak", milestones.synchronizeProgress(MilestoneScope.PLAYER, id,
					"killstreak", stats.getKillstreak(), null));
		synchronizePlaytime(id);
	}

	/**
	 * Clan killstreak is the highest current streak reached by any single member.
	 */
	public void synchronizeClanKillstreak(UUID memberId) {
		if (!ready() || !clanKillstreak || clans == null || !clans.isReady() || memberId == null)
			return;
		Clan clan = clans.getClanByMember(memberId).orElse(null);
		synchronizeClanKillstreak(clan);
	}

	/**
	 * Clan killstreak milestones use the best streak permanently recorded for any
	 * current clan member, rather than a member's temporary active streak.
	 */
	public void synchronizeClanKillstreak(Clan clan) {
		if (!ready() || !clanKillstreak || clans == null || !clans.isReady() || clan == null)
			return;
		java.util.Set<UUID> members = new java.util.LinkedHashSet<>(clan.getMembers().keySet());
		long highestBestStreak = 0L;
		for (me.gdib.core.modules.clans.model.ClanMember member : clan.getMembers().values())
			highestBestStreak = Math.max(highestBestStreak, member.getBestKillstreak());
		java.util.List<Integer> unlocked = milestones.maximizeProgress(MilestoneScope.CLAN, clan.getUniqueId(),
				"killstreak", highestBestStreak, members);
		notifyClanUnlocks(clan, "killstreak", unlocked);
	}

	/** Reconciles playtime milestones after an administrative time adjustment. */
	public void onPlaytimeChanged(UUID id) {
		if (id == null || !ready())
			return;
		synchronizePlaytime(id);
	}

	private void synchronizePlaytime(UUID id) {
		if (!ready() || !playerPlaytime || playtime == null || !playtime.isReady())
			return;
		notifyPlayerUnlocks(id, "playtime",
				milestones.synchronizeProgress(MilestoneScope.PLAYER, id, "playtime", playtime.getSeconds(id), null));
	}

	private void notifyPlayerUnlocks(UUID playerId, String category, java.util.List<Integer> unlocked) {
		if (unlocked == null || unlocked.isEmpty() || messages == null)
			return;
		Player player = Bukkit.getPlayer(playerId);
		if (player == null)
			return;
		for (Integer id : unlocked)
			sendUnlock(player, category, id);
	}

	public void notifyClanUnlocks(Clan clan, String category, java.util.List<Integer> unlocked) {
		if (clan == null || unlocked == null || unlocked.isEmpty() || messages == null)
			return;
		for (UUID member : clan.getMembers().keySet()) {
			Player player = Bukkit.getPlayer(member);
			if (player != null)
				for (Integer id : unlocked)
					sendUnlock(player, category, id);
		}
	}

	private void sendUnlock(Player player, String category, int id) {
		java.util.Map<String, String> values = new java.util.HashMap<>();
		values.put("milestone", String.valueOf(id));
		String categoryName = messages.get("milestones.categories." + category);
        if (categoryName == null || categoryName.trim().isEmpty()
                || categoryName.startsWith("&cMissing message:"))
            categoryName = category;
        values.put("category", categoryName);
		for (String line : messages.getList("milestones.progress.unlocked"))
			player.sendMessage(messages.format(line, values));
	}

	private boolean ready() {
		return milestones != null && milestones.isReady();
	}
}
