package me.gdib.core.modules.tab.layout.model;

import java.util.Objects;

public final class TabLayoutSlot {

    private final int position;
    private final String display;

    public TabLayoutSlot(int position, String display) {

        if (position < 1 || position > 80) {
            throw new IllegalArgumentException("TAB slot position must be between 1 and 80.");
        }

        this.position = position;
        this.display = Objects.requireNonNull(display, "Slot display cannot be null");
    }

    public int getPosition() {
        return position;
    }

    public String getDisplay() {
        return display;
    }

    public boolean hasDisplay() {
        return !display.isBlank();
    }
}
