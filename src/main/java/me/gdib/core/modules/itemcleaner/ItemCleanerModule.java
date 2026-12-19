package me.gdib.core.modules.itemcleaner;

import java.util.List;
import java.util.TreeSet;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.HandlerList;

import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;

/** Global dropped-item cleanup and natural-despawn control. */
public final class ItemCleanerModule extends AbstractModule {

	private ItemCleanerManager manager;
	private ItemCleanerTask task;
	private ItemCleanerListener listener;
	private ItemAgeController ageController;

	public ItemCleanerModule() {
		super(new ModuleDescriptor("item-cleaner", "Automatic and manual dropped-item cleanup.", List.of(), false));
	}

	@Override
	public void onEnable(ModuleContext context) {
		CoreConfig coreConfig = context.getService(CoreConfig.class);
		FileConfiguration configuration = coreConfig.getConfiguration();
		MessageManager messages = context.getService(MessageManager.class);

		int interval = configuration.getInt("item-cleaner.automatic.interval", 300);
		if (interval < 1) {
			context.getPlugin().getLogger()
					.warning("Invalid item-cleaner.automatic.interval; using the default of 300 seconds.");
			interval = 300;
		}

		boolean automaticEnabled = configuration.getBoolean("item-cleaner.automatic.enabled", true);
		boolean warningEnabled = configuration.getBoolean("item-cleaner.automatic.warning.enabled", true);
		TreeSet<Integer> warningTimes = new TreeSet<>();
		List<Integer> configuredWarnings = configuration.getIntegerList("item-cleaner.automatic.warning.times");
		for (Integer value : configuredWarnings) {
			if (value != null && value > 0 && value <= interval) {
				warningTimes.add(value);
			}
		}

		ageController = new ItemAgeController();
		manager = new ItemCleanerManager(messages, ageController);
		listener = new ItemCleanerListener(ageController);
		Bukkit.getPluginManager().registerEvents(listener, context.getPlugin());

		// Reset existing drops immediately, including items that were already
		// close to Bukkit's natural despawn age when the module was enabled.
		manager.preventNaturalDespawn();

		// Keep dropped items from reaching Bukkit's natural despawn age while
		// this module is active. A single periodic sweep avoids one task per item.
		context.runTimer(() -> {
			if (manager != null) {
				manager.preventNaturalDespawn();
			}
		}, 20L, 20L * 30L);

		if (automaticEnabled) {
			task = new ItemCleanerTask(context, manager, messages, interval, warningEnabled, warningTimes);
			task.start();
		}

		context.registerCommand(new ItemCleanerCommand(manager, messages));
		context.getPlugin().getLogger().info("ItemCleaner initialized. Automatic cleanup: "
				+ (automaticEnabled ? "enabled (" + interval + "s)" : "disabled") + ".");
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (listener != null) {
			HandlerList.unregisterAll(listener);
			listener = null;
		}
		if (task != null) {
			task.stop();
			task = null;
		}
		manager = null;
		ageController = null;
	}
}
