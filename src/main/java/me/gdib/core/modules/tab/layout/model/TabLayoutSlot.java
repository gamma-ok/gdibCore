package me.gdib.core.modules.tab.layout.model;

import java.util.Objects;

public final class TabLayoutSlot {

	private final int position;
	private final String display;
	private final String skin;
	private final boolean center;

	public TabLayoutSlot(int position, String display, String skin, boolean center) {

		if (position < 1 || position > 80) {
			throw new IllegalArgumentException("TAB slot position must be between 1 and 80.");
		}

		this.position = position;
		this.display = Objects.requireNonNull(display, "Slot display cannot be null");
		this.skin = skin;
		this.center = center;
	}

	public int getPosition() {
		return position;
	}

	public String getDisplay() {
		return display;
	}

	public String getSkin() {
		return skin;
	}

	public boolean isCentered() {
		return center;
	}

	public boolean hasSkin() {
		return skin != null && !skin.isBlank();
	}

	public boolean hasDisplay() {
		return !display.isBlank();
	}
}
