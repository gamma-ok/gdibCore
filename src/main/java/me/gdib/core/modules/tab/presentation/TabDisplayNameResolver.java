package me.gdib.core.modules.tab.presentation;

import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;

public final class TabDisplayNameResolver {

	private final TabPresentationGroupResolver groupResolver;
	private final TabPlaceholderService placeholderService;
	private final TextFormatter textFormatter;

	public TabDisplayNameResolver(TabPresentationGroupResolver groupResolver, TabPlaceholderService placeholderService,
			TextFormatter textFormatter) {
		this.groupResolver = Objects.requireNonNull(groupResolver, "Group resolver cannot be null");
		this.placeholderService = Objects.requireNonNull(placeholderService, "Placeholder service cannot be null");
		this.textFormatter = Objects.requireNonNull(textFormatter, "Text formatter cannot be null");
	}

	public String resolve(Player target) {
		Objects.requireNonNull(target, "Target player cannot be null");

		TabPresentationProperties properties = groupResolver.resolveProperties(target);

		String tabPrefix = properties.getTabPrefix();
		String tabSuffix = properties.getTabSuffix();
		String customTabName = properties.getCustomTabName();

		boolean hasCustomPresentation = tabPrefix != null || tabSuffix != null || customTabName != null;

		if (!hasCustomPresentation) {
			return null;
		}

		String name = customTabName != null && !customTabName.isEmpty() ? customTabName : target.getName();

		String displayName = (tabPrefix != null ? tabPrefix : "") + name + (tabSuffix != null ? tabSuffix : "");

		displayName = placeholderService.parse(target, displayName);

		return textFormatter.format(displayName);
	}
}
