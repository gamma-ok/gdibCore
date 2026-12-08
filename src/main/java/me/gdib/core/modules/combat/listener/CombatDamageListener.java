package me.gdib.core.modules.combat.listener;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Egg;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.projectiles.ProjectileSource;

import me.gdib.core.modules.combat.config.CombatConfig;
import me.gdib.core.modules.combat.tagging.CombatImpactResolver;
import me.gdib.core.modules.combat.tagging.CombatTagManager;

/** Resolves player-vs-player hits from Bukkit's actual damage event. */
public final class CombatDamageListener implements Listener {
    private final CombatConfig config;
    private final CombatTagManager tags;
    private final CombatImpactResolver impacts;

    public CombatDamageListener(CombatConfig config, CombatTagManager tags, CombatImpactResolver impacts) {
        if (config == null || tags == null || impacts == null)
            throw new IllegalArgumentException("Combat damage dependencies are required");
        this.config = config;
        this.tags = tags;
        this.impacts = impacts;
    }

    /**
     * Do not require positive damage here. In 1.8, eggs, snowballs, fishing hooks and
     * pearls may produce a player-impact event with zero damage. A non-cancelled event
     * still represents the hit. Cancelled PvP events are ignored at MONITOR below.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        Entity victimEntity = event.getEntity();
        Entity damager = event.getDamager();

        // Player attacks a mob: the player is the combat participant.
        if (victimEntity instanceof LivingEntity && !(victimEntity instanceof Player)) {
            if (!config.isTagMobs()) return;
            if (damager instanceof Player) {
                tags.tag((Player) damager);
                return;
            }
            if (damager instanceof Projectile) {
                ProjectileSource source = ((Projectile) damager).getShooter();
                if (source instanceof Player) tags.tag((Player) source);
            }
            return;
        }

        if (!(victimEntity instanceof Player)) return;
        Player victim = (Player) victimEntity;

        if (damager instanceof Player) {
            Player attacker = (Player) damager;
            if (config.isTagPlayers()) impacts.playerImpact(attacker, victim, false);
            return;
        }

        if (damager instanceof Projectile) {
            Projectile projectile = (Projectile) damager;
            ProjectileSource source = projectile.getShooter();
            if (source instanceof Player) {
                Player shooter = (Player) source;
                if (shooter.getUniqueId().equals(victim.getUniqueId())) {
                    if (projectile instanceof Arrow) impacts.selfImpact(victim, config.isSelfBowEnabled());
                    else if (projectile instanceof Egg) impacts.selfImpact(victim, config.isSelfEggEnabled());
                    else if (projectile instanceof Snowball) impacts.selfImpact(victim, config.isSelfSnowballEnabled());
                    else if (projectile instanceof EnderPearl) impacts.selfImpact(victim, config.isSelfEnderPearlEnabled());
                } else if (config.isTagPlayers()) {
                    impacts.playerImpact(shooter, victim, false);
                }
                return;
            }
            if (config.isTagMobs() && source instanceof LivingEntity) tags.tag(victim);
            return;
        }

        if (config.isTagMobs() && damager instanceof LivingEntity) tags.tag(victim);
    }}
