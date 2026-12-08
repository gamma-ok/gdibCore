package me.gdib.core.modules.combat.listener;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PotionSplashEvent;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;

import me.gdib.core.modules.combat.config.CombatConfig;
import me.gdib.core.modules.combat.tagging.CombatImpactResolver;

/** Resolves harmful potion impacts for every player actually affected, including the thrower. */
public final class CombatPotionListener implements Listener {
    private final CombatConfig config;
    private final CombatImpactResolver impacts;

    public CombatPotionListener(CombatConfig config, CombatImpactResolver impacts) {
        if (config == null || impacts == null) throw new IllegalArgumentException("Combat dependencies are required");
        this.config = config;
        this.impacts = impacts;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event) {
        if (!config.isTagPotions()) return;
        boolean instantDamage = false;
        for (PotionEffect effect : event.getPotion().getEffects()) {
            if (PotionEffectType.HARM.equals(effect.getType())) {
                instantDamage = true;
                break;
            }
        }
        if (!instantDamage) return;

        ThrownPotion potion = event.getPotion();
        ProjectileSource source = potion.getShooter();
        if (!(source instanceof Player)) return;
        Player thrower = (Player) source;

        List<Player> otherPlayers = new ArrayList<>();
        boolean throwerAffected = false;
        for (LivingEntity affected : event.getAffectedEntities()) {
            if (!(affected instanceof Player) || event.getIntensity(affected) <= 0.0D) continue;
            Player player = (Player) affected;
            if (player.getUniqueId().equals(thrower.getUniqueId())) throwerAffected = true;
            else otherPlayers.add(player);
        }

        // A splash that affects the thrower and other players tags the thrower through
        // the pair impacts only; do not renew the same timer a second time for self.
        for (Player target : otherPlayers) impacts.potionImpact(thrower, target);
        if (otherPlayers.isEmpty() && throwerAffected) impacts.potionImpact(thrower, thrower);
    }
}
