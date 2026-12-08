package me.gdib.core.modules.scoreboard.context;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tracks special contexts independently for each player and resolves their priority. */
public final class ScoreboardContextManager {

    private final Map<UUID, Set<ScoreboardContext>> contexts = new HashMap<>();
    private final Map<ScoreboardContext, String> boardIds = new EnumMap<>(ScoreboardContext.class);

    public ScoreboardContextManager() {
        for (ScoreboardContext context : ScoreboardContext.values()) {
            boardIds.put(context, context.getBoardId());
        }
    }

    public void activate(UUID playerId, ScoreboardContext context) {
        if (playerId == null || context == null) {
            throw new IllegalArgumentException("Player UUID and context are required");
        }
        contexts.computeIfAbsent(playerId, ignored -> EnumSet.noneOf(ScoreboardContext.class)).add(context);
    }

    public void deactivate(UUID playerId, ScoreboardContext context) {
        if (playerId == null || context == null) {
            return;
        }
        Set<ScoreboardContext> active = contexts.get(playerId);
        if (active == null) {
            return;
        }
        active.remove(context);
        if (active.isEmpty()) {
            contexts.remove(playerId);
        }
    }

    public void clear(UUID playerId) {
        if (playerId != null) {
            contexts.remove(playerId);
        }
    }

    /** Returns the highest-priority active context whose board file is available. */
    public ScoreboardContext getEffectiveContext(UUID playerId, Set<String> availableBoardIds) {
        Set<ScoreboardContext> active = contexts.get(playerId);
        if (active == null || active.isEmpty() || availableBoardIds == null) {
            return null;
        }
        List<ScoreboardContext> ordered = new ArrayList<>(active);
        ordered.sort(Comparator.comparingInt(ScoreboardContext::getPriority).reversed());
        for (ScoreboardContext context : ordered) {
            if (availableBoardIds.contains(boardIds.get(context))) {
                return context;
            }
        }
        return null;
    }

    public String getEffectiveBoardId(UUID playerId, Set<String> availableBoardIds) {
        ScoreboardContext effective = getEffectiveContext(playerId, availableBoardIds);
        return effective == null ? null : boardIds.get(effective);
    }

    public boolean hasContext(UUID playerId, ScoreboardContext context) {
        Set<ScoreboardContext> active = contexts.get(playerId);
        return active != null && active.contains(context);
    }

    public void clearAll() {
        contexts.clear();
    }
}
