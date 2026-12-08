package me.gdib.core.modules.cooldowns;

import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

import me.gdib.core.common.event.EventBus;
import me.gdib.core.common.message.MessageManager;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.PluginManager;
import me.gdib.core.modules.cooldowns.listener.CooldownActionListener;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig;
import me.gdib.core.modules.cooldowns.service.CooldownService;
import me.gdib.core.modules.cooldowns.event.CooldownEndedEvent;
import me.gdib.core.modules.cooldowns.model.CooldownEndReason;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.util.Collections;

/** Loads cooldown definitions and owns the shared cooldown timer engine. */
public final class CooldownsModule extends AbstractModule {

	private static final long EXPIRATION_SWEEP_TICKS = 2L;

	private CooldownsConfig configuration;
	private CooldownService cooldownService;
	private int expirationTaskId = -1;
	private CooldownActionListener actionListener;

	public CooldownsModule() {
		super(new ModuleDescriptor("cooldowns", "Shared cooldown and warmup timer engine.", java.util.List.of(), true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		Objects.requireNonNull(context, "ModuleContext cannot be null");
		context.getPlugin().getLogger().info("Loading Cooldowns configuration...");

		FileConfiguration yaml = context.getModuleConfig().getConfig();
		configuration = CooldownsConfig.load(yaml, message -> context.getPlugin().getLogger().warning(message));

		cooldownService = new CooldownService(configuration, context.getService(EventBus.class),
				context.getPlugin().getLogger());

		MessageManager messages = context.getService(MessageManager.class);
		actionListener = new CooldownActionListener(cooldownService, messages);
		context.subscribe(CooldownEndedEvent.class, event -> {
			if (event.getReason() != CooldownEndReason.EXPIRED)
				return;
			String action = event.getInstance().getCooldownId();
			if (!java.util.Arrays.asList("apple", "gapple", "ender-pearl", "rod", "bow-boost").contains(action))
				return;
			Player player = Bukkit.getPlayer(event.getInstance().getPlayerId());
			if (player != null && player.isOnline()) {
				String template = messages.get("cooldowns.ended");
				if (template.contains("Missing message:"))
					messages.send(player, "&aCooldown &e" + action + " &ahas expired.");
				else
					messages.send(player, "cooldowns.ended", Collections.singletonMap("action", action.replace('-', ' ')));
			}
		});
		PluginManager pluginManager = context.getPlugin().getServer().getPluginManager();
		pluginManager.registerEvents(actionListener, context.getPlugin());

		// One shared sweep task for every player's active timers. Remaining time
		// is calculated from monotonic timestamps, never decremented per tick.
		expirationTaskId = context.runTimer(() -> {
			if (cooldownService != null)
				cooldownService.expireDue();
		}, EXPIRATION_SWEEP_TICKS, EXPIRATION_SWEEP_TICKS);

		context.getPlugin().getLogger()
				.info("Cooldowns configuration loaded. Definitions: " + configuration.getCooldowns().size());
		context.getPlugin().getLogger().info("Cooldown timer engine initialized successfully.");
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (actionListener != null) {
			HandlerList.unregisterAll(actionListener);
			actionListener = null;
		}
		if (expirationTaskId >= 0) {
			context.cancelTask(expirationTaskId);
			expirationTaskId = -1;
		}
		if (cooldownService != null) {
			cooldownService.shutdown();
			cooldownService = null;
		}
		configuration = null;
	}

	public CooldownsConfig getConfiguration() {
		return configuration;
	}

	/** Returns null when the Cooldowns module is not enabled. */
	public CooldownService getCooldownService() {
		return cooldownService;
	}
}
