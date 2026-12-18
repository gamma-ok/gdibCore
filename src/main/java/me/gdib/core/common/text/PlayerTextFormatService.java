package me.gdib.core.common.text;

import java.util.Objects;
import java.util.regex.Pattern;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

/** Applies player-input formatting permissions consistently across text channels. */
public final class PlayerTextFormatService {
    private static final Pattern FORMAT_CODES = Pattern.compile("(?i)(?:&|§)[0-9A-FK-OR]");

    public boolean containsFormatCodes(String input) {
        return input != null && FORMAT_CODES.matcher(input).find();
    }

    /** Unauthorized formatting codes are removed without altering message text. */
    public String formatInput(Player player, String input, String permission) {
        Objects.requireNonNull(input, "Input cannot be null");
        if (player != null && permission != null && player.hasPermission(permission))
            return ChatColor.translateAlternateColorCodes('&', input);
        return FORMAT_CODES.matcher(input).replaceAll("");
    }

    public boolean canUseFormatCodes(Player player, String input, String permission) {
        return !containsFormatCodes(input)
                || (player != null && permission != null && player.hasPermission(permission));
    }
}
