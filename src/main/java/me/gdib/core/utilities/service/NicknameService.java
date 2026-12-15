package me.gdib.core.utilities.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletableFuture;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.utilities.storage.NicknameRepository;
import me.gdib.core.utilities.storage.NicknameRepository.NicknameRecord;

/** Owns permanent custom nicknames and applies them to online player display names. */
public final class NicknameService {
    private final NicknameRepository repository;
    private final SchedulerManager scheduler;
    private final TextFormatter formatter;
    private final Map<UUID, NicknameRecord> records = new LinkedHashMap<>();
    private final CompletableFuture<Void> initialization = new CompletableFuture<>();
    private final int maxLength;
    private final List<CompletableFuture<Void>> pendingWrites = new CopyOnWriteArrayList<>();
    private boolean ready;
    private boolean closed;

    public NicknameService(StorageManager storage, SchedulerManager scheduler, TextFormatter formatter, int maxLength) {
        if (maxLength < 1) throw new IllegalArgumentException("Nickname max length must be positive.");
        this.repository = new NicknameRepository(storage);
        this.scheduler = scheduler;
        this.formatter = formatter;
        this.maxLength = maxLength;
    }

    public CompletableFuture<Void> initialize() {
        repository.loadAll().whenComplete((loaded, error) -> {
            try {
                scheduler.runSync(() -> {
                    if (closed) {
                        initialization.completeExceptionally(new IllegalStateException("Nickname service was closed."));
                        return;
                    }
                    if (error != null) {
                        initialization.completeExceptionally(error);
                        return;
                    }
                    records.clear();
                    records.putAll(loaded);
                    ready = true;
                    for (Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                        apply(player);
                    }
                    initialization.complete(null);
                });
            } catch (RuntimeException schedulingError) {
                initialization.completeExceptionally(schedulingError);
            }
        });
        return initialization;
    }

    public boolean isReady() { return ready && !closed; }
    public int getMaxLength() { return maxLength; }

    public String validate(String rawNickname) {
        if (rawNickname == null || rawNickname.trim().isEmpty()) return "empty";

        // Color and formatting codes are metadata; only the visible nickname is validated.
        String visible = rawNickname.replaceAll("(?i)&[0-9A-FK-OR]", "");
        if (visible.trim().isEmpty()) return "empty";
        if (visible.matches(".*\\s+.*")) return "spaces";
        if (!visible.matches("[\\p{L}\\p{N}]+")) return "characters";
        if (visible.length() > maxLength) return "length";
        return null;
    }

    public CompletableFuture<Void> set(Player target, String rawNickname) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("Nickname service is closed."));
        if (target == null) return CompletableFuture.failedFuture(new IllegalArgumentException("Target cannot be null."));
        String colored = formatter.colorize(rawNickname);
        NicknameRecord record = new NicknameRecord(target.getUniqueId(), target.getName(), colored);
        records.put(target.getUniqueId(), record);
        target.setDisplayName(colored);
        return track(repository.save(record));
    }

    public CompletableFuture<Void> clear(Player target) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("Nickname service is closed."));
        if (target == null) return CompletableFuture.failedFuture(new IllegalArgumentException("Target cannot be null."));
        records.remove(target.getUniqueId());
        target.setDisplayName(target.getName());
        return track(repository.delete(target.getUniqueId()));
    }

    public void onJoin(Player player) {
        if (player == null || closed) return;
        if (ready) apply(player);
        else initialization.thenRun(() -> scheduler.runSync(() -> {
            if (!closed && player.isOnline()) apply(player);
        }));
    }

    private void apply(Player player) {
        if (closed || player == null || !player.isOnline()) return;
        NicknameRecord record = records.get(player.getUniqueId());
        String display = record == null ? player.getName() : record.getNickname();
        player.setDisplayName(display);
        if (record != null) {
            record.setName(player.getName());
            track(repository.save(record));
        }
    }

    private CompletableFuture<Void> track(CompletableFuture<Void> write) {
        pendingWrites.add(write);
        write.whenComplete((ignored, error) -> pendingWrites.remove(write));
        return write;
    }

    public String getNickname(Player player) {
        if (player == null) return "";
        NicknameRecord record = records.get(player.getUniqueId());
        return record == null ? player.getName() : record.getNickname();
    }

    public UUID findPlayerIdByName(String name) {
        if (!isReady() || name == null) return null;
        for (NicknameRecord record : records.values()) {
            if (record.getName().equalsIgnoreCase(name)) return record.getUniqueId();
        }
        return null;
    }

    public boolean hasNickname(UUID id) {
        return id != null && records.containsKey(id);
    }

    /** Prevents new service work and exposes completion of writes already submitted to storage. */
    public CompletableFuture<Void> shutdown() {
        if (closed) return CompletableFuture.completedFuture(null);
        closed = true;
        ready = false;
        records.clear();
        CompletableFuture<?>[] writes = pendingWrites.toArray(new CompletableFuture<?>[0]);
        return CompletableFuture.allOf(writes);
    }
}
