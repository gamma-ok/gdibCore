package me.gdib.core.modules.milestones.storage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.modules.milestones.model.MilestoneScope;

/** Durable journal for reward deliveries. STARTED steps are never replayed automatically. */
public final class MilestoneDeliveryJournal {
    public enum State { PREPARED, IN_PROGRESS, COMPLETED, NEEDS_REVIEW }
    public enum StepState { PENDING, STARTED, COMPLETED }

    public static final class Entry {
        private final String key;
        private final State state;
        private final List<String> steps;
        private final Map<String, StepState> stepStates;
        private final String detail;
        private final boolean newlyCreated;
        private final MilestoneScope scope;
        private final UUID ownerId;
        private final String category;
        private final int milestoneId;
        private final UUID claimantId;

        private Entry(String key, State state, List<String> steps, Map<String, StepState> stepStates, String detail,
                boolean newlyCreated, MilestoneScope scope, UUID ownerId, String category, int milestoneId, UUID claimantId) {
            this.key = key; this.state = state; this.steps = steps; this.stepStates = stepStates;
            this.detail = detail; this.newlyCreated = newlyCreated; this.scope = scope; this.ownerId = ownerId;
            this.category = category; this.milestoneId = milestoneId; this.claimantId = claimantId;
        }
        public String getKey() { return key; }
        public State getState() { return state; }
        public List<String> getSteps() { return new ArrayList<>(steps); }
        public StepState getStepState(String step) { return stepStates.getOrDefault(step, StepState.PENDING); }
        public String getDetail() { return detail; }
        public boolean isNewlyCreated() { return newlyCreated; }
        public MilestoneScope getScope() { return scope; }
        public UUID getOwnerId() { return ownerId; }
        public String getCategory() { return category; }
        public int getMilestoneId() { return milestoneId; }
        public UUID getClaimantId() { return claimantId; }
        public Map<String, StepState> getStepStates() { return new LinkedHashMap<>(stepStates); }
    }

    private static final String PREFIX = "milestones:delivery:";
    private final StorageManager storage;

    public MilestoneDeliveryJournal(StorageManager storage) { this.storage = storage; }

    public CompletableFuture<List<Entry>> loadUnfinished() {
        return storage.loadAll(PREFIX).thenApply(rows -> {
            List<Entry> result = new ArrayList<>();
            for (Map.Entry<String, String> row : rows.entrySet()) {
                Entry entry = decode(row.getKey(), row.getValue());
                if (entry.getState() != State.COMPLETED) result.add(entry);
            }
            return result;
        });
    }

    public CompletableFuture<Entry> begin(MilestoneScope scope, UUID ownerId, String category,
            int milestoneId, UUID claimantId, List<String> stepIds) {
        String key = key(scope, ownerId, category, milestoneId, claimantId);
        return storage.load(key).thenCompose(existing -> {
            if (existing.isPresent()) return CompletableFuture.completedFuture(decode(key, existing.get()));
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("state", State.PREPARED.name());
            yaml.set("scope", scope.name()); yaml.set("owner", ownerId.toString());
            yaml.set("category", category); yaml.set("milestone", milestoneId);
            yaml.set("claimant", claimantId.toString()); yaml.set("steps", new ArrayList<>(stepIds));
            yaml.set("detail", "");
            return storage.save(key, yaml.saveToString()).thenApply(ignored -> decode(key, yaml.saveToString(), true));
        });
    }

    public CompletableFuture<Entry> markStepStarted(Entry entry, String stepId) {
        if (!entry.steps.contains(stepId)) return failed(new IllegalArgumentException("Unknown delivery step: " + stepId));
        if (entry.getStepState(stepId) == StepState.COMPLETED) return CompletableFuture.completedFuture(entry);
        if (entry.getStepState(stepId) == StepState.STARTED)
            return failed(new IllegalStateException("Delivery step is already STARTED and requires reconciliation: " + stepId));
        return update(entry, State.IN_PROGRESS, stepId, StepState.STARTED, entry.detail);
    }

    public CompletableFuture<Entry> markStepCompleted(Entry entry, String stepId) {
        if (entry.getStepState(stepId) != StepState.STARTED)
            return failed(new IllegalStateException("Delivery step was not STARTED: " + stepId));
        return update(entry, State.IN_PROGRESS, stepId, StepState.COMPLETED, entry.detail);
    }

    public CompletableFuture<Entry> complete(Entry entry) {
        for (String step : entry.steps) if (entry.getStepState(step) != StepState.COMPLETED)
            return failed(new IllegalStateException("Cannot complete delivery; step remains unfinished: " + step));
        return update(entry, State.COMPLETED, null, null, "");
    }

    public CompletableFuture<Entry> requireReview(Entry entry, String detail) {
        return update(entry, State.NEEDS_REVIEW, null, null, detail == null ? "Unknown delivery outcome" : detail);
    }

    private CompletableFuture<Entry> update(Entry entry, State state, String step, StepState stepState, String detail) {
        YamlConfiguration yaml = encode(entry, state, step, stepState, detail);
        return storage.save(entry.key, yaml.saveToString()).thenApply(ignored -> decode(entry.key, yaml.saveToString()));
    }

    private YamlConfiguration encode(Entry entry, State state, String step, StepState stepState, String detail) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("state", state.name()); yaml.set("steps", entry.steps); yaml.set("detail", detail);
        if (entry.scope != null) yaml.set("scope", entry.scope.name());
        if (entry.ownerId != null) yaml.set("owner", entry.ownerId.toString());
        if (entry.category != null) yaml.set("category", entry.category);
        yaml.set("milestone", entry.milestoneId);
        if (entry.claimantId != null) yaml.set("claimant", entry.claimantId.toString());
        entry.stepStates.forEach((id, value) -> yaml.set("step-states." + id, value.name()));
        if (step != null) yaml.set("step-states." + step, stepState.name());
        return yaml;
    }

    private Entry decode(String key, String value) { return decode(key, value, false); }

    private Entry decode(String key, String value, boolean newlyCreated) {
        YamlConfiguration yaml = new YamlConfiguration();
        try { yaml.loadFromString(value); } catch (Exception ex) { throw new IllegalStateException("Malformed delivery journal: " + key, ex); }
        State state = State.valueOf(yaml.getString("state", State.NEEDS_REVIEW.name()));
        List<String> steps = yaml.getStringList("steps");
        Map<String, StepState> states = new LinkedHashMap<>();
        if (yaml.isConfigurationSection("step-states")) for (String id : yaml.getConfigurationSection("step-states").getKeys(false)) {
            try { states.put(id, StepState.valueOf(yaml.getString("step-states." + id))); }
            catch (RuntimeException ignored) { states.put(id, StepState.STARTED); }
        }
        MilestoneScope scope = null;
        UUID owner = null, claimant = null;
        try { if (yaml.getString("scope") != null) scope = MilestoneScope.valueOf(yaml.getString("scope")); } catch (RuntimeException ignored) { }
        try { if (yaml.getString("owner") != null) owner = UUID.fromString(yaml.getString("owner")); } catch (RuntimeException ignored) { }
        try { if (yaml.getString("claimant") != null) claimant = UUID.fromString(yaml.getString("claimant")); } catch (RuntimeException ignored) { }
        return new Entry(key, state, steps, states, yaml.getString("detail", ""), newlyCreated, scope, owner,
                yaml.getString("category"), yaml.getInt("milestone", -1), claimant);
    }

    /**
     * Removes a completed delivery record only as part of an explicit administrative reset.
     * In-flight or uncertain deliveries are never deleted, because doing so could permit a duplicate.
     */
    public CompletableFuture<Void> deleteCompleted(MilestoneScope scope, UUID ownerId, String category,
            int milestoneId, UUID claimantId) {
        String storageKey = key(scope, ownerId, category, milestoneId, claimantId);
        return storage.load(storageKey).thenCompose(existing -> {
            if (!existing.isPresent()) return CompletableFuture.completedFuture(null);
            Entry entry = decode(storageKey, existing.get());
            if (entry.getState() != State.COMPLETED)
                return failed(new IllegalStateException("Cannot reset a delivery that is not COMPLETED: " + storageKey));
            return storage.delete(storageKey);
        });
    }

    private String key(MilestoneScope scope, UUID owner, String category, int milestone, UUID claimant) {
        String identity = scope.name() + "|" + owner + "|" + category + "|" + milestone + "|" + claimant;
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(identity.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> CompletableFuture<T> failed(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<>(); future.completeExceptionally(error); return future;
    }
}
