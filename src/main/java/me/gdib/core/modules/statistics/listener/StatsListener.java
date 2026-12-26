package me.gdib.core.modules.statistics.listener;

import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.projectiles.ProjectileSource;
import me.gdib.core.modules.statistics.service.StatsService;
import me.gdib.core.common.combat.AntiFarmingService;

/** Captures confirmed PvP damage and player deaths for Stats. */
public final class StatsListener implements Listener {
	private final StatsService stats;
	private final AntiFarmingService antiFarming;

	public StatsListener(StatsService stats, AntiFarmingService antiFarming) {
		this.stats = stats;
		this.antiFarming = antiFarming;
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onJoin(PlayerJoinEvent event) {
		stats.onJoin(event.getPlayer());
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onQuit(PlayerQuitEvent event) {
		stats.onQuit(event.getPlayer());
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDamage(EntityDamageByEntityEvent event) {
		if (!(event.getEntity() instanceof Player))
			return;
		double damage = event.getFinalDamage();
		if (damage <= 0.0D)
			return;

		Player victim = (Player) event.getEntity();
		Entity damager = event.getDamager();
		Player attacker = null;
		boolean arrow = false;

		if (damager instanceof Player) {
			attacker = (Player) damager;
		} else if (damager instanceof Projectile) {
			Projectile projectile = (Projectile) damager;
			ProjectileSource source = projectile.getShooter();
			if (source instanceof Player) {
				attacker = (Player) source;
				arrow = projectile instanceof Arrow;
			}
		}

		if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId()))
			return;
		if (!antiFarming.isDamageProgressionAllowed(attacker, victim))
			return;
		stats.recordDamage(attacker, victim, damage);
		if (arrow)
			stats.recordArrowHit(attacker, victim, damage);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onDeath(PlayerDeathEvent event) {
		stats.applyDeathPenalty(event.getEntity());
		if (antiFarming.isAllowed(event))
			stats.recordDeath(event.getEntity(), event.getEntity().getKiller());
	}
}
