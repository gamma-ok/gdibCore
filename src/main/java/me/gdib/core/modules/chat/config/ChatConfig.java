package me.gdib.core.modules.chat.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Immutable runtime view of the Chat module configuration. */
public final class ChatConfig {
	private final FileConfiguration source;

	public ChatConfig(FileConfiguration source) {
		this.source = Objects.requireNonNull(source, "Chat config cannot be null");
	}

	public boolean enabled(String path, boolean fallback) {
		return source.getBoolean(path + ".enabled", fallback);
	}

	public String string(String path, String fallback) {
		return source.getString(path, fallback);
	}

	public int integer(String path, int fallback) {
		return Math.max(0, source.getInt(path, fallback));
	}

	public List<String> strings(String path) {
		return Collections.unmodifiableList(new ArrayList<>(source.getStringList(path)));
	}

	public ConfigurationSection section(String path) {
		return source.getConfigurationSection(path);
	}

	public FileConfiguration source() {
		return source;
	}
}
