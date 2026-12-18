package me.gdib.core.modules.lunarclient.nametag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import me.clip.placeholderapi.PlaceholderAPI;
import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.lunarclient.condition.ConditionRegistry;
import me.gdib.core.modules.lunarclient.placeholder.NametagPlaceholderRegistry;
import me.gdib.core.modules.tab.presentation.TabNametagPresentationService;
import me.gdib.core.modules.tab.belowname.BelowNameObjectiveManager;

/** Renders configured lines separately for each target/viewer pair. */
public final class LunarNametagFormatter {
	private final TabNametagPresentationService tabPresentation;
	private final PlaceholderManager corePlaceholders;
	private final boolean placeholderApiEnabled;
	private final ConditionRegistry conditions;
	private final NametagPlaceholderRegistry placeholders;
	private final TextFormatter textFormatter;
	private final BelowNameObjectiveManager belowNameObjective;

	public LunarNametagFormatter(TabNametagPresentationService tabPresentation, PlaceholderManager corePlaceholders,
			ConditionRegistry conditions, NametagPlaceholderRegistry placeholders, TextFormatter textFormatter,
			BelowNameObjectiveManager belowNameObjective) {
		this.tabPresentation = Objects.requireNonNull(tabPresentation, "TAB presentation cannot be null");
		this.corePlaceholders = Objects.requireNonNull(corePlaceholders, "Placeholder manager cannot be null");
		this.placeholderApiEnabled = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
		this.conditions = Objects.requireNonNull(conditions, "Condition registry cannot be null");
		this.placeholders = Objects.requireNonNull(placeholders, "Placeholder registry cannot be null");
		this.textFormatter = Objects.requireNonNull(textFormatter, "Text formatter cannot be null");
		this.belowNameObjective = belowNameObjective;
	}

	public List<String> format(Player target, Player viewer, List<NametagLine> configuredLines) {
		NametagContext context = new NametagContext(target, viewer);
		List<String> result = new ArrayList<>();

		boolean targetInStaffMode = conditions.test("staffmode_active", context);
		boolean targetInBuildMode = conditions.test("buildmode", context);

		// Either mode suppresses normal extra lines. If both are active, show
		// both indicators in the same order as the YAML configuration.
		if (targetInStaffMode || targetInBuildMode) {
			for (NametagLine line : configuredLines) {
				boolean isStaffModeLine = line.getConditions().contains("staffmode");
				boolean isBuildModeLine = line.getConditions().contains("buildmode");

				if (isStaffModeLine && targetInStaffMode && areConditionsMet(line, context)) {
					result.add(renderLine(line, target, context));
				} else if (isBuildModeLine && targetInBuildMode && areConditionsMet(line, context)) {
					result.add(renderLine(line, target, context));
				}
			}

			result.add(tabPresentation.resolve(target));
			appendHealthLine(result, target);
			return Collections.unmodifiableList(result);
		}

		// Normal state: mode indicators are not rendered unless their mode is active.
		for (NametagLine line : configuredLines) {
			if (line.getConditions().contains("staffmode") || line.getConditions().contains("buildmode"))
				continue;
			if (!areConditionsMet(line, context))
				continue;
			result.add(renderLine(line, target, context));
		}

		result.add(tabPresentation.resolve(target));
		appendHealthLine(result, target);
		return Collections.unmodifiableList(result);
	}

	private void appendHealthLine(List<String> result, Player target) {
		if (belowNameObjective == null || !belowNameObjective.isEnabled()) return;
		String healthLine = belowNameObjective.resolveHealthLine(target);
		if (healthLine != null && !healthLine.isEmpty()) result.add(healthLine);
	}

	private boolean areConditionsMet(NametagLine line, NametagContext context) {
		for (String condition : line.getConditions()) {
			if (!conditions.test(condition, context))
				return false;
		}
		return true;
	}

	private String renderLine(NametagLine line, Player target, NametagContext context) {
		String rendered = placeholders.parse(line.getText(), context);
		rendered = corePlaceholders.parse(target, rendered);
		if (placeholderApiEnabled)
			rendered = PlaceholderAPI.setPlaceholders(target, rendered);
		return textFormatter.format(rendered);
	}

}
