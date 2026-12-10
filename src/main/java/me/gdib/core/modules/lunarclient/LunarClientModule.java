package me.gdib.core.modules.lunarclient;

import java.util.Arrays;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.kernel.AbstractModule;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.kernel.ModuleDescriptor;
import me.gdib.core.modules.lunarclient.condition.ConditionRegistry;
import me.gdib.core.modules.lunarclient.cps.CpsListener;
import me.gdib.core.modules.lunarclient.cps.CpsTracker;
import me.gdib.core.modules.lunarclient.config.LunarClientConfig;
import me.gdib.core.modules.lunarclient.integration.ApolloIntegration;
import me.gdib.core.modules.lunarclient.nametag.FreezeTimeFormatter;
import me.gdib.core.modules.lunarclient.nametag.LunarNametagFormatter;
import me.gdib.core.modules.lunarclient.nametag.LunarNametagUpdater;
import me.gdib.core.modules.lunarclient.nametag.NametagLine;
import me.gdib.core.modules.lunarclient.placeholder.NametagPlaceholderRegistry;
import me.gdib.core.modules.staffmode.service.StaffFreezeService;
import me.gdib.core.modules.staffmode.service.StaffModeService;
import me.gdib.core.modules.tab.presentation.TabNametagPresentationService;
import me.gdib.core.modules.worlds.service.WorldsService;

/** Lunar Client integrations. Apollo remains an optional runtime dependency. */
public final class LunarClientModule extends AbstractModule {
	private ConditionRegistry conditions;
	private NametagPlaceholderRegistry placeholders;
	private ApolloIntegration apollo;
	private LunarNametagUpdater updater;
	private CpsTracker cpsTracker;
	private CpsListener cpsListener;
	private int updateTaskId = -1;

	public LunarClientModule() {
		super(new ModuleDescriptor("lunar-client", "Lunar Client integrations.", Arrays.asList("tab", "staffmode"),
				true));
	}

	@Override
	public void onEnable(ModuleContext context) {
		LunarClientConfig config = new LunarClientConfig(context.getService(CoreConfig.class));
		if (!config.isEnabled() || !config.isNametagEnabled())
			return;

		conditions = new ConditionRegistry();
		placeholders = new NametagPlaceholderRegistry();
		StaffModeService staffMode = context.getOptionalService(StaffModeService.class).orElse(null);
		StaffFreezeService freezeService = context.getOptionalService(StaffFreezeService.class).orElse(null);
		WorldsService worlds = context.getOptionalService(WorldsService.class).orElse(null);

		// Internal target-state condition, independent of who is observing.
		conditions.register("staffmode_active", pair -> staffMode != null && staffMode.isInStaffMode(pair.getTarget()));
		// StaffMode indicator is restricted to staff viewers.
		conditions.register("staffmode", pair -> staffMode != null && staffMode.isInStaffMode(pair.getTarget())
				&& pair.getViewer().hasPermission("gdib.staff"));
		// BuildMode is public and visible to every Lunar viewer.
		conditions.register("buildmode", pair -> worlds != null && worlds.isBuildMode(pair.getTarget()));
		// Freeze status is public: every Lunar viewer can see the frozen target's
		// timer.
		conditions.register("frozen", pair -> freezeService != null && freezeService.isFrozen(pair.getTarget()));
		// Staff statistics are shown to staff observers, but never above their own
		// character.
		conditions.register("viewer_staff", pair -> staffMode != null && staffMode.isInStaffMode(pair.getViewer())
				&& !pair.getViewer().getUniqueId().equals(pair.getTarget().getUniqueId()));

		cpsTracker = new CpsTracker();
		cpsListener = new CpsListener(cpsTracker);
		Bukkit.getPluginManager().registerEvents(cpsListener, context.getPlugin());
		placeholders.register("cps", pair -> Integer
				.toString(cpsTracker.getCps(pair.getTarget().getUniqueId(), System.currentTimeMillis())));
		placeholders.register("freeze_time", pair -> {
			if (freezeService == null) {
				return "0s";
			}
			long elapsed = freezeService.getFrozenDurationMillis(pair.getTarget());
			return elapsed < 0L ? "0s" : FreezeTimeFormatter.format(elapsed);
		});

		context.registerService(ConditionRegistry.class, conditions);
		context.registerService(NametagPlaceholderRegistry.class, placeholders);

		TabNametagPresentationService tabPresentation = context.getOptionalService(TabNametagPresentationService.class)
				.orElse(null);
		if (tabPresentation == null) {
			context.getPlugin().getLogger()
					.warning("Lunar Client nametag engine is unavailable because TAB presentation service is missing.");
			return;
		}

		LunarNametagFormatter formatter = new LunarNametagFormatter(tabPresentation,
				context.getService(PlaceholderManager.class), conditions, placeholders,
				context.getService(TextFormatter.class));
		context.registerService(LunarNametagFormatter.class, formatter);

		if (!Bukkit.getPluginManager().isPluginEnabled(ApolloIntegration.PLUGIN_NAME)) {
			context.getPlugin().getLogger()
					.info("Apollo is not installed; Lunar Client nametags are waiting for Apollo.");
			return;
		}

		apollo = new ApolloIntegration(context.getPlugin(), context.getService(TextFormatter.class));
		if (!apollo.initialize())
			return;

		List<NametagLine> lines = config.getNametagLines();
		updater = new LunarNametagUpdater(apollo, formatter, lines);
		// Refresh every 2 ticks (~100 ms); unchanged nametags are not resent.
		updateTaskId = context.runTimer(updater, 1L, 2L);
		context.getPlugin().getLogger().info("Lunar Client nametag integration enabled through Apollo.");
	}

	@Override
	public void onDisable(ModuleContext context) {
		if (updater != null) {
			updater.resetAll();
			updater = null;
		}
		if (updateTaskId >= 0) {
			context.cancelTask(updateTaskId);
			updateTaskId = -1;
		}
		if (cpsListener != null) {
			HandlerList.unregisterAll(cpsListener);
			cpsListener = null;
		}
		if (cpsTracker != null) {
			cpsTracker.clear();
			cpsTracker = null;
		}
		context.unregisterService(LunarNametagFormatter.class);
		context.unregisterService(ConditionRegistry.class);
		context.unregisterService(NametagPlaceholderRegistry.class);
		if (conditions != null)
			conditions.clear();
		if (placeholders != null)
			placeholders.clear();
		conditions = null;
		placeholders = null;
		apollo = null;
	}
}
