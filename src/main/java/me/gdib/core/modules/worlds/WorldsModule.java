package me.gdib.core.modules.worlds;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.bukkit.event.HandlerList;

import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.spawn.service.SpawnService;
import me.gdib.core.modules.worlds.command.BuildModeCommand;
import me.gdib.core.modules.worlds.service.WorldsService;

/** Global world access, protection and BuildMode module. */
public final class WorldsModule extends AbstractModule {

	private WorldsService worldsService;

	public WorldsModule() {
		super(new ModuleDescriptor("worlds", "Global world access and protection system.", List.of(), true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		CoreConfig coreConfig = context.getService(CoreConfig.class);
		org.bukkit.configuration.file.FileConfiguration config = coreConfig.getConfiguration();

		Set<String> allowedWorlds = new LinkedHashSet<>();
		List<String> configuredWorlds = config.getStringList("worlds.allowed-worlds");
		for (String world : configuredWorlds) {
			if (world != null && !world.trim().isEmpty())
				allowedWorlds.add(world.trim().toLowerCase(Locale.ROOT));
		}

		if (allowedWorlds.isEmpty()) {
			context.getPlugin().getLogger().warning(
					"Worlds module is enabled but worlds.allowed-worlds is empty. All world access will be blocked.");
		}

		SpawnService spawnService = context.getOptionalService(SpawnService.class).orElse(null);
		MessageManager messages = context.getService(MessageManager.class);

		worldsService = new WorldsService(context.getPlugin(), messages, spawnService, allowedWorlds,
				config.getBoolean("worlds.can-build", false), config.getBoolean("worlds.can-break", false),
				config.getBoolean("worlds.fall-damage", true),
                config.getBoolean("worlds.can-mob-grief", false), context);

		context.getPlugin().getServer().getPluginManager().registerEvents(worldsService, context.getPlugin());
		context.registerService(WorldsService.class, worldsService);
		context.registerCommand(new BuildModeCommand(worldsService, messages));

		// Re-check online players on startup and every configuration reload.
		worldsService.enforceOnlinePlayers();

		context.getPlugin().getLogger().info("Worlds module initialized. Allowed worlds: " + allowedWorlds.size());
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (worldsService != null) {
			HandlerList.unregisterAll(worldsService);
			worldsService.shutdown();
			context.unregisterService(WorldsService.class);
			worldsService = null;
		}
	}
}
