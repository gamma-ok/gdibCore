package me.gdib.core.modules.clans.listener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.clans.model.Clan;

/** Applies clan progression only after a confirmed player death. */
public final class ClanProgressionListener implements Listener {
    private final ClanService clans;
    private final ClansConfig config;
    private final MessageManager messages;
    private final Map<UUID, Long> killstreaks = new HashMap<>();

    public ClanProgressionListener(ClanService clans, ClansConfig config, MessageManager messages) {
        this.clans = clans;
        this.config = config;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        UUID victimId = victim.getUniqueId();
        if (killer != null) {
            Clan killerClan = clans.getClanByMember(killer.getUniqueId()).orElse(null);
            Clan victimClan = clans.getClanByMember(victimId).orElse(null);
            if (killerClan != null && victimClan != null
                    && killerClan.getUniqueId().equals(victimClan.getUniqueId())) return;
        }
        long streak = 0L;
        if (killer != null && !killer.getUniqueId().equals(victimId)) {
            streak = killstreaks.getOrDefault(killer.getUniqueId(), 0L) + 1L;
            killstreaks.put(killer.getUniqueId(), streak);
        }
        killstreaks.remove(victimId);
        if (killer == null || killer.getUniqueId().equals(victimId)) {
            // A death without a player killer still applies the victim clan penalty.
            clans.recordPvPKill(null, victimId, 0.0, config.getDeathPoints(), 0L,
                    config.getDeathXp(), config.getBaseXp(), config.getIncreasePerLevel(), 0L)
                    .whenComplete((levels, error) -> Bukkit.getScheduler().runTask(
                            Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
                        if (error != null) { Bukkit.getLogger().warning("[Clans] Could not record clan death: " + rootMessage(error)); return; }
                        broadcastProgress(victimId, "clans.progression.death", config.getDeathPoints(), config.getDeathXp());
                    }));
            return;
        }
        final long currentStreak = streak;
        clans.recordPvPKill(killer.getUniqueId(), victimId, config.getKillPoints(), config.getDeathPoints(),
                config.getKillXp(), config.getDeathXp(), config.getBaseXp(), config.getIncreasePerLevel(), currentStreak)
                .whenComplete((levels, error) -> Bukkit.getScheduler().runTask(
                        Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
                    if (error != null) { Bukkit.getLogger().warning("[Clans] Could not record clan PvP progression: " + rootMessage(error)); return; }
                    broadcastProgress(killer.getUniqueId(), "clans.progression.kill", config.getKillPoints(), config.getKillXp());
                    broadcastProgress(victimId, "clans.progression.death", config.getDeathPoints(), config.getDeathXp());
                    if (levels != null && levels > 0) {
                        Clan clan = clans.getClanByMember(killer.getUniqueId()).orElse(null);
                        if (clan != null) broadcastLevelUp(clan, levels);
                    }
                }));
    }

    private void broadcastProgress(UUID memberId, String path, double points, long xp) {
        Clan clan = clans.getClanByMember(memberId).orElse(null);
        if (clan == null) return;
        Map<String, String> values = new HashMap<>();
        values.put("points", String.format(java.util.Locale.US, "%.2f", points));
        values.put("xp", String.valueOf(xp));
        Player source = Bukkit.getPlayer(memberId);
        String playerName = source == null
                ? clans.getClanByMember(memberId).map(c -> c.getMember(memberId).getName()).orElse("Unknown")
                : source.getName();
        values.put("player", playerName);
        values.put("total_points", String.format(java.util.Locale.US, "%.2f", clan.getPoints()));
        values.put("total_xp", String.valueOf(clan.getTotalXp()));
        for (String line : messages.getList(path)) {
            String formatted = line;
            for (Map.Entry<String, String> entry : values.entrySet()) formatted = formatted.replace("<" + entry.getKey() + ">", entry.getValue());
            for (UUID id : clan.getMembers().keySet()) {
                Player online = Bukkit.getPlayer(id);
                if (online != null) online.sendMessage(formatted);
            }
        }
    }

    private void broadcastLevelUp(Clan clan, int levels) {
        Map<String, String> values = new HashMap<>();
        values.put("level", String.valueOf(clan.getLevel()));
        for (String line : messages.getList("clans.progression.level-up")) {
            String formatted = line.replace("<level>", values.get("level"));
            for (UUID id : clan.getMembers().keySet()) {
                Player online = Bukkit.getPlayer(id);
                if (online != null) online.sendMessage(formatted);
            }
        }
    }

    private String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
