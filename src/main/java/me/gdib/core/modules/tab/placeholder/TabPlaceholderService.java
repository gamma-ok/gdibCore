package me.gdib.core.modules.tab.placeholder;

import java.util.Objects;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.clip.placeholderapi.PlaceholderAPI;
import me.gdib.core.common.placeholder.PlaceholderManager;

public final class TabPlaceholderService {

	private final PlaceholderManager placeholderManager;
	private final boolean placeholderApiEnabled;

	public TabPlaceholderService(PlaceholderManager placeholderManager) {

		this.placeholderManager = Objects.requireNonNull(placeholderManager, "PlaceholderManager cannot be null");

		this.placeholderApiEnabled = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
	}

	/**
	 * Resolves internal and external placeholders for a player.
	 *
	 * Resolution order: 1. gdibCore internal placeholders. 2. PlaceholderAPI, when
	 * available.
	 */
	public String parse(Player player, String text) {

		Objects.requireNonNull(player, "Player cannot be null");
		Objects.requireNonNull(text, "Text cannot be null");

		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("Placeholder parsing must run on the main server thread.");
		}

		// 1. Resolve gdibCore placeholders.
		String result = placeholderManager.parse(player, text);

		// 2. Resolve external placeholders.
		if (placeholderApiEnabled) {
			result = PlaceholderAPI.setPlaceholders(player, result);
		}

		return result;
	}

	public boolean isPlaceholderApiEnabled() {
		return placeholderApiEnabled;
	}
}
