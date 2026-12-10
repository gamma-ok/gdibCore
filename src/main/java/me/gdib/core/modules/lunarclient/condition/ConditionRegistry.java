package me.gdib.core.modules.lunarclient.condition;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import me.gdib.core.modules.lunarclient.nametag.NametagContext;

/** Extensible registry for conditions contributed by gdibCore modules. */
public final class ConditionRegistry {
	private final Map<String, NametagCondition> conditions = new LinkedHashMap<>();

	public synchronized void register(String key, NametagCondition condition) {
		String normalized = normalize(key);
		if (conditions.containsKey(normalized))
			throw new IllegalStateException("Nametag condition already registered: " + normalized);
		conditions.put(normalized, Objects.requireNonNull(condition, "Condition cannot be null"));
	}

	public synchronized void unregister(String key) {
		conditions.remove(normalize(key));
	}

	public synchronized boolean contains(String key) {
		return conditions.containsKey(normalize(key));
	}

	public synchronized boolean test(String key, NametagContext context) {
		NametagCondition condition = conditions.get(normalize(key));
		return condition != null && condition.test(context);
	}

	public synchronized Map<String, NametagCondition> snapshot() {
		return Collections.unmodifiableMap(new LinkedHashMap<>(conditions));
	}

	public synchronized void clear() {
		conditions.clear();
	}

	private String normalize(String key) {
		Objects.requireNonNull(key, "Condition key cannot be null");
		String normalized = key.trim().toLowerCase(Locale.ROOT);
		if (!normalized.matches("[a-z0-9_.-]+"))
			throw new IllegalArgumentException("Invalid condition key: " + key);
		return normalized;
	}
}
