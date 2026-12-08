package me.gdib.core.modules.scoreboard.rotation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Maintains one shared rotation index for all players using the normal scoreboard context. */
public final class ScoreboardRotationManager {

    private final List<String> boardIds;
    private final boolean enabled;
    private int currentIndex;

    public ScoreboardRotationManager(List<String> availableBoardIds, boolean enabled) {
        Objects.requireNonNull(availableBoardIds, "Available board IDs cannot be null");
        if (availableBoardIds.isEmpty()) {
            throw new IllegalArgumentException("At least one valid board is required for rotation");
        }
        this.boardIds = Collections.unmodifiableList(new ArrayList<>(availableBoardIds));
        this.enabled = enabled && this.boardIds.size() > 1;
        this.currentIndex = 0;
    }

    public String getCurrentBoardId() {
        return boardIds.get(currentIndex);
    }

    /** Advances the shared index, wrapping to the first configured valid board. */
    public String advance() {
        if (enabled) {
            currentIndex = (currentIndex + 1) % boardIds.size();
        }
        return getCurrentBoardId();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getBoardCount() {
        return boardIds.size();
    }

    public List<String> getBoardIds() {
        return boardIds;
    }
}
