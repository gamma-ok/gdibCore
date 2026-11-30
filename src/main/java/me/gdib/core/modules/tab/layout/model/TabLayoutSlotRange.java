package me.gdib.core.modules.tab.layout.model;

public final class TabLayoutSlotRange {

	private final int startSlot;
	private final int endSlot;

	public TabLayoutSlotRange(int startSlot, int endSlot) {

		if (startSlot < 1 || endSlot > 80 || startSlot > endSlot) {
			throw new IllegalArgumentException("Invalid TAB slot range: " + startSlot + "-" + endSlot);
		}

		this.startSlot = startSlot;
		this.endSlot = endSlot;
	}

	public int getStartSlot() {
		return startSlot;
	}

	public int getEndSlot() {
		return endSlot;
	}

	public boolean contains(int slot) {
		return slot >= startSlot && slot <= endSlot;
	}

	public int getCapacity() {
		return endSlot - startSlot + 1;
	}

	public boolean overlaps(TabLayoutSlotRange other) {

		if (other == null) {
			return false;
		}

		return startSlot <= other.endSlot && endSlot >= other.startSlot;
	}
}
