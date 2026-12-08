package me.gdib.core.modules.combat.service;

import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.entity.Player;
import me.gdib.core.modules.combat.api.CombatService;
import me.gdib.core.modules.cooldowns.model.CooldownResult;
import me.gdib.core.modules.cooldowns.service.CooldownService;

/** Combat state is represented exclusively by the shared Cooldowns timer with ID 'combat'. */
public final class CombatServiceImpl implements CombatService {

    public static final String COOLDOWN_ID = "combat";

    private final CooldownService cooldowns;
    private final Logger logger;

    public CombatServiceImpl(CooldownService cooldowns, Logger logger) {
        if (cooldowns == null || logger == null) throw new IllegalArgumentException("Cooldowns and logger are required");
        this.cooldowns = cooldowns;
        this.logger = logger;
    }

    @Override
    public boolean tag(Player player) {
        if (player == null || !player.isOnline()) return false;
        CooldownResult result = cooldowns.startConfigured(player, COOLDOWN_ID);
        if (result.getStatus() == CooldownResult.Status.UNKNOWN_COOLDOWN) {
            logger.warning("Combat could not tag " + player.getName() + ": cooldown 'combat' is not defined.");
            return false;
        }
        return result.getStatus() == CooldownResult.Status.STARTED
                || result.getStatus() == CooldownResult.Status.RENEWED;
    }

    @Override
    public boolean tag(UUID playerId, double durationSeconds) {
        if (playerId == null || durationSeconds <= 0.0D) return false;
        CooldownResult result = cooldowns.startOrRenew(playerId, COOLDOWN_ID, durationSeconds);
        if (result.getStatus() == CooldownResult.Status.UNKNOWN_COOLDOWN) {
            logger.warning("Combat could not tag offline UUID " + playerId + ": cooldown 'combat' is not defined.");
            return false;
        }
        return result.getStatus() == CooldownResult.Status.STARTED
                || result.getStatus() == CooldownResult.Status.RENEWED;
    }

    @Override
    public double getDurationSeconds(UUID playerId) {
        if (playerId == null) return 0.0D;
        me.gdib.core.modules.cooldowns.model.CooldownInstance active =
                cooldowns.getActive(playerId, COOLDOWN_ID);
        return active == null ? 0.0D : active.getDurationNanos() / 1_000_000_000.0D;
    }

    @Override
    public boolean isInCombat(Player player) {
        return player != null && isInCombat(player.getUniqueId());
    }

    @Override
    public boolean isInCombat(UUID playerId) {
        return playerId != null && cooldowns.hasActive(playerId, COOLDOWN_ID);
    }

    @Override
    public long getRemainingSeconds(Player player) {
        return player == null ? 0L : getRemainingSeconds(player.getUniqueId());
    }

    @Override
    public long getRemainingSeconds(UUID playerId) {
        return playerId == null ? 0L : cooldowns.getRemainingSeconds(playerId, COOLDOWN_ID);
    }

    @Override
    public boolean reset(Player player) {
        return player != null && reset(player.getUniqueId());
    }

    @Override
    public boolean reset(UUID playerId) {
        return playerId != null && cooldowns.cancel(playerId, COOLDOWN_ID);
    }
}
