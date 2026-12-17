package me.gdib.core.modules.clans.listener;

import java.util.Optional;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.projectiles.ProjectileSource;

import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.service.ClanService;

/** Prevents friendly fire between clan members and allied clans. */
public final class ClanCombatProtectionListener implements Listener {
    private final ClanService clans;
    private final ClansConfig config;
    private final MessageManager messages;

    public ClanCombatProtectionListener(ClanService clans, ClansConfig config, MessageManager messages) {
        if (clans == null || config == null || messages == null)
            throw new IllegalArgumentException("Clan combat protection dependencies are required");
        this.clans = clans;
        this.config = config;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player))
            return;

        Player victim = (Player) event.getEntity();
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId()))
            return;

        Optional<Clan> attackerClan = clans.getClanByMember(attacker.getUniqueId());
        Optional<Clan> victimClan = clans.getClanByMember(victim.getUniqueId());
        if (!attackerClan.isPresent() || !victimClan.isPresent())
            return;

        Clan attacking = attackerClan.get();
        Clan defending = victimClan.get();
        if (attacking.getUniqueId().equals(defending.getUniqueId())) {
            if (config.isProtectMembers() && !attacking.isPvpEnabled()) {
                event.setCancelled(true);
                messages.send(attacker, "clans.combat.member-protected", java.util.Collections.<String, String>emptyMap());
            }
            return;
        }

        boolean allied = attacking.getAllies().contains(defending.getUniqueId())
                || defending.getAllies().contains(attacking.getUniqueId());
        if (allied && config.isProtectAllies()) {
            event.setCancelled(true);
            messages.send(attacker, "clans.combat.ally-protected", java.util.Collections.<String, String>emptyMap());
        }
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player)
            return (Player) damager;
        if (damager instanceof Projectile) {
            ProjectileSource shooter = ((Projectile) damager).getShooter();
            if (shooter instanceof Player)
                return (Player) shooter;
        }
        return null;
    }
}
