package me.gdib.core.modules.tab.group.format;

import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.common.placeholder.PlaceholderManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.group.manager.TabGroupResolver;
import me.gdib.core.modules.tab.group.model.TabFormattedGroup;
import me.gdib.core.modules.tab.group.model.TabGroup;
import me.gdib.core.modules.tab.group.model.TabGroupProperties;

public final class TabGroupFormatter {

    private final TabGroupResolver groupResolver;
    private final PlaceholderManager placeholderManager;
    private final TextFormatter textFormatter;

    public TabGroupFormatter(
            TabGroupResolver groupResolver,
            PlaceholderManager placeholderManager,
            TextFormatter textFormatter
    ) {
        this.groupResolver = Objects.requireNonNull(
                groupResolver,
                "TabGroupResolver cannot be null"
        );

        this.placeholderManager = Objects.requireNonNull(
                placeholderManager,
                "PlaceholderManager cannot be null"
        );

        this.textFormatter = Objects.requireNonNull(
                textFormatter,
                "TextFormatter cannot be null"
        );
    }

    public TabFormattedGroup format(Player player) {
        Objects.requireNonNull(player, "Player cannot be null");

        TabGroup group = groupResolver.resolve(player);

        if (group == null) {
            throw new IllegalStateException(
                    "No TAB group could be resolved for "
                            + player.getName()
            );
        }

        TabGroupProperties properties =
                group.getPropertiesForWorld(
                        player.getWorld().getName()
                );

        String tabPrefix = formatValue(
                player, properties.getTabPrefix()
        );

        String tabSuffix = formatValue(
                player, properties.getTabSuffix()
        );

        String customTabName = formatValue(
                player, properties.getCustomTabName()
        );

        String tagPrefix = formatValue(
                player, properties.getTagPrefix()
        );

        String tagSuffix = formatValue(
                player, properties.getTagSuffix()
        );

        // Use the real player name when no custom name is configured.
        if (customTabName.isEmpty()) {
            customTabName = player.getName();
        }

        return new TabFormattedGroup(
                group.getName(),
                tabPrefix,
                tabSuffix,
                customTabName,
                tagPrefix,
                tagSuffix
        );
    }

    private String formatValue(Player player, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }

        String parsed = placeholderManager.parse(player, value);

        if (parsed == null) {
            parsed = value;
        }

        return textFormatter.colorize(parsed);
    }
}
