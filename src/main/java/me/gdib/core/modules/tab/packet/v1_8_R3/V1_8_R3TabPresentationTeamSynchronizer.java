package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.tab.placeholder.TabPlaceholderService;
import me.gdib.core.modules.tab.presentation.TabPresentationGroupResolver;
import me.gdib.core.modules.tab.presentation.TabPresentationProperties;
import me.gdib.core.modules.tab.presentation.TabPresentationSynchronizer;

public final class V1_8_R3TabPresentationTeamSynchronizer implements TabPresentationSynchronizer {

	private final V1_8_R3TabPresentationTeamManager teamManager;

	private final TabPresentationGroupResolver groupResolver;

	private final TabPlaceholderService placeholderService;

	private final TextFormatter textFormatter;

	private final Set<String> warnedInvalidProperties = new HashSet<>();

	public V1_8_R3TabPresentationTeamSynchronizer(V1_8_R3TabPresentationTeamManager teamManager,
			TabPresentationGroupResolver groupResolver, TabPlaceholderService placeholderService,
			TextFormatter textFormatter) {
		this.teamManager = Objects.requireNonNull(teamManager, "PresentationTeamManager cannot be null");

		this.groupResolver = Objects.requireNonNull(groupResolver, "GroupResolver cannot be null");

		this.placeholderService = Objects.requireNonNull(placeholderService, "PlaceholderService cannot be null");

		this.textFormatter = Objects.requireNonNull(textFormatter, "TextFormatter cannot be null");
	}

	public void synchronize() {
		ensureMainThread();

		for (Player viewer : Bukkit.getOnlinePlayers()) {
			synchronize(viewer);
		}
	}

	public void synchronize(Player viewer) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		if (!viewer.isOnline()) {
			return;
		}

		UUID viewerId = viewer.getUniqueId();

		Map<UUID, Player> desiredPlayers = new LinkedHashMap<>();

		// 1. Build the desired target player list.
		for (Player target : Bukkit.getOnlinePlayers()) {

			if (target == null || !target.isOnline()) {
				continue;
			}

			desiredPlayers.put(target.getUniqueId(), target);
		}

		// 2. Retrieve current registrations.
		Map<UUID, String> currentTeams = teamManager.getRegisteredTeams(viewerId);

		// 3. Remove teams belonging to offline players.
		for (UUID targetId : currentTeams.keySet()) {

			if (!desiredPlayers.containsKey(targetId)) {
				teamManager.unregister(viewer, targetId);
			}
		}

		// 4. Register or update all online players.
		for (Player target : desiredPlayers.values()) {

			TabPresentationProperties properties = groupResolver.resolveProperties(target);

			Objects.requireNonNull(properties, "GroupResolver cannot return null properties");

			// 5. Obtain the actual LuckPerms group weight.
			int luckPermsWeight = groupResolver.getLuckPermsWeight(target);

			String prefix = normalize(properties.getTagPrefix());

			String suffix = normalize(properties.getTagSuffix());

			// 6. Resolve internal and PlaceholderAPI placeholders.
			prefix = placeholderService.parse(target, prefix);

			suffix = placeholderService.parse(target, suffix);

			// 7. Translate Minecraft color codes.
			prefix = textFormatter.colorize(prefix);

			suffix = textFormatter.colorize(suffix);

			// 8. Validate Minecraft 1.8 team property limits.
			prefix = validateProperty(target, "prefix", prefix);

			suffix = validateProperty(target, "suffix", suffix);

			// 9. Register using the LuckPerms weight.
			teamManager.register(viewer, target.getUniqueId(), luckPermsWeight, target.getName(), prefix, suffix,
					!target.hasPotionEffect(PotionEffectType.INVISIBILITY));
		}
	}

	private String validateProperty(Player target, String property, String value) {
		String warningKey = target.getUniqueId() + ":" + property;

		if (value.length() <= 16) {
			warnedInvalidProperties.remove(warningKey);
			return value;
		}

		if (warnedInvalidProperties.add(warningKey)) {
			Bukkit.getLogger()
					.warning("[gdibCore] TAB: The " + property + " for player " + target.getName()
							+ " exceeds the Minecraft 1.8 limit of 16 characters. "
							+ "The property will be displayed empty. " + "Current length: " + value.length());
		}

		return "";
	}

	public void clear(Player viewer) {
		ensureMainThread();

		Objects.requireNonNull(viewer, "Viewer cannot be null");

		teamManager.clear(viewer);
	}

	public void forget(UUID viewerId) {
		ensureMainThread();

		Objects.requireNonNull(viewerId, "Viewer UUID cannot be null");

		teamManager.forget(viewerId);
	}

	private String normalize(String value) {
		return value == null ? "" : value;
	}

	private void ensureMainThread() {
		if (!Bukkit.isPrimaryThread()) {
			throw new IllegalStateException("Presentation synchronization must run " + "on the main server thread.");
		}
	}
}
