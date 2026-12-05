package me.gdib.core.modules.tab.layout;

import java.util.List;
import java.util.Objects;

import org.bukkit.entity.Player;

import me.gdib.core.modules.tab.layout.config.TabLayoutFileConfig.PlayerSection;
import me.gdib.core.modules.tab.presentation.TabGroupMembershipProvider;

public final class TabPlayerGroupResolver {

	private final TabLayoutManager layoutManager;
	private final TabGroupMembershipProvider membershipProvider;

	public TabPlayerGroupResolver(TabLayoutManager layoutManager, TabGroupMembershipProvider membershipProvider) {
		this.layoutManager = Objects.requireNonNull(layoutManager, "TabLayoutManager cannot be null");

		this.membershipProvider = membershipProvider;
	}

	/**
	 * Resolves the player section assigned to a player.
	 *
	 * Sections are evaluated in configuration order. Sections without permissions
	 * are used as fallbacks.
	 *
	 * @param player player whose section must be resolved
	 * @return resolved player section, or null if none matches
	 */
	public PlayerSection resolve(Player player) {

		Objects.requireNonNull(player, "Player cannot be null");

		// Resolve the first matching permission-based section.
		List<PlayerSection> sections = layoutManager.getPlayerSections();

		PlayerSection fallbackSection = null;

		for (PlayerSection section : sections) {

			// Sections without permissions apply to everyone else.
			if (!section.hasPermission()) {

				if (fallbackSection == null) {
					fallbackSection = section;
				}

				continue;
			}

			// The first matching permission-based section wins.
			if (player.hasPermission(section.getPermission())) {
				return section;
			}
		}

		// 3. Use the fallback section if no permission matched.
		return fallbackSection;
	}

	/**
	 * Returns the highest LuckPerms weight inherited by the player.
	 *
	 * This value is used to order players within the configured layout sections.
	 *
	 * @param player player whose LuckPerms weight must be obtained
	 * @return highest inherited weight, or 0 if unavailable
	 */
	public int getLuckPermsWeight(Player player) {
		Objects.requireNonNull(player, "Player cannot be null");
		return membershipProvider == null ? 0 : membershipProvider.getHighestWeight(player);
	}

}
