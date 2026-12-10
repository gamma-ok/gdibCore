package me.gdib.core.modules.lunarclient.nametag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable YAML representation of a nametag line. */
public final class NametagLine {
	private final String text;
	private final List<String> conditions;

	public NametagLine(String text, List<String> conditions) {
		this.text = Objects.requireNonNull(text, "Line text cannot be null");
		this.conditions = Collections
				.unmodifiableList(new ArrayList<>(conditions == null ? Collections.<String>emptyList() : conditions));
	}

	public String getText() {
		return text;
	}

	public List<String> getConditions() {
		return conditions;
	}
}
