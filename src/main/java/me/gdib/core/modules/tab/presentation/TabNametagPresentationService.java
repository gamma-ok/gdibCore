package me.gdib.core.modules.tab.presentation;

import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;

/**
 * Exposes TAB's resolved nametag presentation to integrations that need to
 * preserve the configured tag prefix and suffix.
 *
 * This service is read-only: it does not create or modify scoreboard teams,
 * player-info packets, or TAB layout entries.
 */
public final class TabNametagPresentationService {

    private final TabPresentationGroupResolver groupResolver;
    private final TabPlaceholderService placeholderService;
    private final TextFormatter textFormatter;

    public TabNametagPresentationService(TabPresentationGroupResolver groupResolver,
            TabPlaceholderService placeholderService, TextFormatter textFormatter) {
        this.groupResolver = Objects.requireNonNull(groupResolver, "Group resolver cannot be null");
        this.placeholderService = Objects.requireNonNull(placeholderService, "Placeholder service cannot be null");
        this.textFormatter = Objects.requireNonNull(textFormatter, "Text formatter cannot be null");
    }

    /**
     * Resolves the target's TAB nametag line, including configured tag prefix
     * and suffix, internal/external placeholders, and legacy color codes.
     */
    public String resolve(Player target) {
        Objects.requireNonNull(target, "Target player cannot be null");

        TabPresentationProperties properties = groupResolver.resolveProperties(target);
        String prefix = properties.getTagPrefix();
        String suffix = properties.getTagSuffix();

        String result = (prefix == null ? "" : prefix) + target.getName() + (suffix == null ? "" : suffix);
        result = placeholderService.parse(target, result);

        return textFormatter.format(result);
    }
}
