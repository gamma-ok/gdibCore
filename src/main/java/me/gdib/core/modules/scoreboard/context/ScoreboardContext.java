package me.gdib.core.modules.scoreboard.context;

/** Special per-player scoreboard contexts, ordered from highest to lowest priority. */
public enum ScoreboardContext {
    STAFF_MODE("staffmode", 200),
    KOTH("koth", 100);

    private final String boardId;
    private final int priority;

    ScoreboardContext(String boardId, int priority) {
        this.boardId = boardId;
        this.priority = priority;
    }

    public String getBoardId() { return boardId; }
    public int getPriority() { return priority; }
}
