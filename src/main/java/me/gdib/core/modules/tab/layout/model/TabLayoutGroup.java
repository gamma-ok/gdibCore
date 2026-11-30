package me.gdib.core.modules.tab.layout.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public final class TabLayoutGroup {

	private final String name;
	private final List<TabLayoutSlotRange> ranges;
	private final int priority;
	private final String permission;

	public TabLayoutGroup(String name, List<TabLayoutSlotRange> ranges, int priority, String permission) {

		this.name = Objects.requireNonNull(name, "Group name cannot be null").trim();

		if (this.name.isEmpty()) {
			throw new IllegalArgumentException("Group name cannot be empty.");
		}

		Objects.requireNonNull(ranges, "Group ranges cannot be null");

		if (ranges.isEmpty()) {
			throw new IllegalArgumentException("A layout group must contain at least one slot range.");
		}

		List<TabLayoutSlotRange> validatedRanges = new ArrayList<>(ranges);

		if (validatedRanges.contains(null)) {
			throw new IllegalArgumentException("Group ranges cannot contain null values.");
		}

		validatedRanges.sort(Comparator.comparingInt(TabLayoutSlotRange::getStartSlot));

		for (int i = 1; i < validatedRanges.size(); i++) {

			TabLayoutSlotRange previous = validatedRanges.get(i - 1);
			TabLayoutSlotRange current = validatedRanges.get(i);

			if (previous.overlaps(current)) {
				throw new IllegalArgumentException("Overlapping ranges in group " + this.name);
			}
		}

		this.ranges = Collections.unmodifiableList(validatedRanges);
		this.priority = priority;

		this.permission = permission == null ? null : permission.trim();

		if (this.permission != null && this.permission.isEmpty()) {
			throw new IllegalArgumentException("Group permission cannot be empty.");
		}
	}

	/**
	 * Backwards-compatible constructor for a single range.
	 */
	public TabLayoutGroup(String name, int startSlot, int endSlot, int priority, String permission) {
		this(name, Collections.singletonList(new TabLayoutSlotRange(startSlot, endSlot)), priority, permission);
	}

	public String getName() {
		return name;
	}

	public List<TabLayoutSlotRange> getRanges() {
		return ranges;
	}

	public int getPriority() {
		return priority;
	}

	public String getPermission() {
		return permission;
	}

	public boolean hasPermission() {
		return permission != null;
	}

	public boolean containsSlot(int slot) {

		for (TabLayoutSlotRange range : ranges) {
			if (range.contains(slot)) {
				return true;
			}
		}

		return false;
	}

	public int getCapacity() {

		int capacity = 0;

		for (TabLayoutSlotRange range : ranges) {
			capacity += range.getCapacity();
		}

		return capacity;
	}

	/**
	 * @deprecated Use getRanges() because a group can have multiple independent
	 *             ranges.
	 */
	@Deprecated
	public int getStartSlot() {
		return ranges.get(0).getStartSlot();
	}

	/**
	 * @deprecated Use getRanges() because a group can have multiple independent
	 *             ranges.
	 */
	@Deprecated
	public int getEndSlot() {
		return ranges.get(ranges.size() - 1).getEndSlot();
	}
}
