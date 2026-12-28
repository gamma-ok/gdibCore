package me.gdib.core.modules.koth.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.common.storage.StorageManager;

/** Durable one-step journal for pending KoTH item claims. Interrupted transfers are never replayed automatically. */
public final class KothRewardDeliveryJournal {
    public enum State { PREPARED, IN_PROGRESS, COMPLETED, NEEDS_REVIEW }
    public enum StepState { PENDING, STARTED, COMPLETED }

    public static final class Entry {
        private final String key;
        private final UUID playerId;
        private final String rewardId;
        private final State state;
        private final StepState stepState;
        private final String detail;

        private Entry(String key, UUID playerId, String rewardId, State state, StepState stepState, String detail) {
            this.key = key;
            this.playerId = playerId;
            this.rewardId = rewardId;
            this.state = state;
            this.stepState = stepState;
            this.detail = detail;
        }
        public String getKey() { return key; }
        public UUID getPlayerId() { return playerId; }
        public String getRewardId() { return rewardId; }
        public State getState() { return state; }
        public StepState getStepState() { return stepState; }
        public String getDetail() { return detail; }
    }

    private static final String PREFIX = "koth:delivery-journal:";
    private final StorageManager storage;

    public KothRewardDeliveryJournal(StorageManager storage) { this.storage = storage; }

    public CompletableFuture<List<Entry>> loadAll() {
        return storage.loadAll(PREFIX).thenApply(rows -> {
            List<Entry> entries = new ArrayList<>();
            for (Map.Entry<String, String> row : rows.entrySet()) {
                try { entries.add(decode(row.getKey(), row.getValue())); }
                catch (RuntimeException exception) {
                    entries.add(new Entry(row.getKey(), null, null, State.NEEDS_REVIEW, StepState.STARTED,
                            "Malformed journal record: " + exception.getMessage()));
                }
            }
            return entries;
        });
    }

    public CompletableFuture<Entry> begin(UUID playerId, String rewardId) {
        String key = key(playerId, rewardId);
        return storage.load(key).thenCompose(existing -> {
            if (existing.isPresent()) return CompletableFuture.completedFuture(decode(key, existing.get()));
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("player", playerId.toString());
            yaml.set("reward", rewardId);
            yaml.set("state", State.PREPARED.name());
            yaml.set("step", StepState.PENDING.name());
            yaml.set("detail", "");
            return storage.save(key, yaml.saveToString()).thenApply(ignored -> decode(key, yaml.saveToString()));
        });
    }

    public CompletableFuture<Entry> resetPrepared(Entry entry) {
        if (entry.getState() != State.IN_PROGRESS || entry.getStepState() != StepState.STARTED)
            return failed(new IllegalStateException("Only a STARTED claim can be reset before item transfer."));
        return update(entry, State.PREPARED, StepState.PENDING, "Transfer did not begin; safe to retry.");
    }

    public CompletableFuture<Entry> markStarted(Entry entry) {
        if (entry.getState() != State.PREPARED || entry.getStepState() != StepState.PENDING)
            return failed(new IllegalStateException("Claim is not in a replayable PREPARED state."));
        return update(entry, State.IN_PROGRESS, StepState.STARTED, "");
    }

    public CompletableFuture<Entry> markCompleted(Entry entry) {
        if (entry.getState() != State.IN_PROGRESS || entry.getStepState() != StepState.STARTED)
            return failed(new IllegalStateException("Claim transfer was not STARTED."));
        return update(entry, State.IN_PROGRESS, StepState.COMPLETED, "");
    }

    public CompletableFuture<Entry> complete(Entry entry) {
        if (entry.getStepState() != StepState.COMPLETED)
            return failed(new IllegalStateException("Cannot complete a claim with an unfinished transfer."));
        return update(entry, State.COMPLETED, StepState.COMPLETED, "");
    }

    public CompletableFuture<Entry> requireReview(Entry entry, String detail) {
        return update(entry, State.NEEDS_REVIEW, entry.getStepState(),
                detail == null ? "Unknown claim outcome." : detail);
    }

    private CompletableFuture<Entry> update(Entry entry, State state, StepState step, String detail) {
        YamlConfiguration yaml = encode(entry, state, step, detail);
        return storage.save(entry.key, yaml.saveToString())
                .thenApply(ignored -> decode(entry.key, yaml.saveToString()));
    }

    private YamlConfiguration encode(Entry entry, State state, StepState step, String detail) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("player", entry.playerId.toString());
        yaml.set("reward", entry.rewardId);
        yaml.set("state", state.name());
        yaml.set("step", step.name());
        yaml.set("detail", detail);
        return yaml;
    }

    private Entry decode(String key, String raw) {
        YamlConfiguration yaml = new YamlConfiguration();
        try { yaml.loadFromString(raw); }
        catch (Exception exception) { throw new IllegalStateException("Malformed KoTH delivery journal entry.", exception); }
        UUID playerId = UUID.fromString(yaml.getString("player"));
        String rewardId = yaml.getString("reward");
        State state = State.valueOf(yaml.getString("state", State.NEEDS_REVIEW.name()));
        StepState step = StepState.valueOf(yaml.getString("step", StepState.STARTED.name()));
        return new Entry(key, playerId, rewardId, state, step, yaml.getString("detail", ""));
    }

    private String key(UUID playerId, String rewardId) { return PREFIX + playerId + ":" + rewardId; }

    private static <T> CompletableFuture<T> failed(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(error);
        return future;
    }
}
