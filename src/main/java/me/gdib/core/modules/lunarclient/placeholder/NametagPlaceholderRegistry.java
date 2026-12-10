package me.gdib.core.modules.lunarclient.placeholder;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import me.gdib.core.modules.lunarclient.nametag.NametagContext;

/** Extensible placeholder registry; keys are used without percent signs. */
public final class NametagPlaceholderRegistry {
	private final Map<String, NametagPlaceholder> placeholders = new LinkedHashMap<>();

	public synchronized void register(String key, NametagPlaceholder placeholder) {
		String normalized = normalize(key);
		if (placeholders.containsKey(normalized))
			throw new IllegalStateException("Nametag placeholder already registered: " + normalized);
		placeholders.put(normalized, Objects.requireNonNull(placeholder, "Placeholder cannot be null"));
	}

	public synchronized void unregister(String key) {
		placeholders.remove(normalize(key));
	}

	public synchronized boolean contains(String key) {
		return placeholders.containsKey(normalize(key));
	}

	public synchronized String resolve(String key, NametagContext context) {
		NametagPlaceholder provider = placeholders.get(normalize(key));
		return provider == null ? null : provider.resolve(context);
	}

	public synchronized String parse(String text, NametagContext context) {
		String result = text;
		for (Map.Entry<String, NametagPlaceholder> entry : new LinkedHashMap<>(placeholders).entrySet()) {
			String token = "%" + entry.getKey() + "%";
			if (!result.contains(token))
				continue;
			String value = entry.getValue().resolve(context);
			if (value != null)
				result = result.replace(token, value);
		}
		return result;
	}

	public synchronized void clear() {
		placeholders.clear();
	}

	private String normalize(String key) {
		Objects.requireNonNull(key, "Placeholder key cannot be null");
		String normalized = key.trim().toLowerCase(Locale.ROOT);
		if (!normalized.matches("[a-z0-9_.-]+"))
			throw new IllegalArgumentException("Invalid placeholder key: " + key);
		return normalized;
	}
}
