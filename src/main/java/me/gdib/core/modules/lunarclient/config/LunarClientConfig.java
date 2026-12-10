package me.gdib.core.modules.lunarclient.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.configuration.file.FileConfiguration;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.modules.lunarclient.nametag.NametagLine;

/** Reads Lunar Client options and line definitions from root config.yml. */
public final class LunarClientConfig {
	private final FileConfiguration configuration;

	public LunarClientConfig(CoreConfig coreConfig) {
		Objects.requireNonNull(coreConfig, "CoreConfig cannot be null");
		this.configuration = coreConfig.getConfiguration();
	}

	public boolean isEnabled() {
		return configuration.getBoolean("modules.lunar-client", true);
	}

	public boolean isBeamEnabled() {
		return configuration.getBoolean("lunar-client.beam", true);
	}

	public boolean isTeamViewerEnabled() {
		return configuration.getBoolean("lunar-client.team-viewer", true);
	}

	public boolean isAllyViewerEnabled() {
		return configuration.getBoolean("lunar-client.ally-viewer", true);
	}

	public boolean isWaypointsEnabled() {
		return configuration.getBoolean("lunar-client.waypoints", true);
	}

	public boolean isNametagEnabled() {
		return configuration.getBoolean("lunar-client.nametag.enabled", true);
	}

	public List<NametagLine> getNametagLines() {
		List<NametagLine> lines = new ArrayList<>();
		List<Map<?, ?>> entries = configuration.getMapList("lunar-client.nametag.format");
		for (int index = 0; index < entries.size(); index++) {
			Map<?, ?> entry = entries.get(index);
			Object rawText = entry.get("text");
			if (!(rawText instanceof String) || ((String) rawText).trim().isEmpty())
				continue;
			List<String> conditions = new ArrayList<>();
			Object rawCondition = entry.get("condition");
			if (rawCondition instanceof String) {
				conditions.add(((String) rawCondition).trim());
			} else if (rawCondition instanceof List<?>) {
				for (Object value : (List<?>) rawCondition)
					if (value instanceof String && !((String) value).trim().isEmpty())
						conditions.add(((String) value).trim());
			} else if (rawCondition instanceof Map<?, ?>) {
				for (Map.Entry<?, ?> condition : ((Map<?, ?>) rawCondition).entrySet()) {
					if (Boolean.TRUE.equals(condition.getValue()))
						conditions.add(String.valueOf(condition.getKey()));
				}
			}
			lines.add(new NametagLine((String) rawText, conditions));
		}
		return Collections.unmodifiableList(lines);
	}
}
