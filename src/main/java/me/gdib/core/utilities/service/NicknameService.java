package me.gdib.core.utilities.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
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
        repository.loadAll().whenComplete((loaded, error) -> scheduler.runSync(() -> {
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
        }));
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
        if (target == null) return CompletableFuture.failedFuture(new IllegalArgumentException("Target cannot be null."));
        String colored = formatter.colorize(rawNickname);
        NicknameRecord record = new NicknameRecord(target.getUniqueId(), target.getName(), colored);
        records.put(target.getUniqueId(), record);
        target.setDisplayName(colored);
        return repository.save(record);
    }

    public CompletableFuture<Void> clear(Player target) {
        if (target == null) return CompletableFuture.failedFuture(new IllegalArgumentException("Target cannot be null."));
        records.remove(target.getUniqueId());
        target.setDisplayName(target.getName());
        return repository.delete(target.getUniqueId());
    }

    public void onJoin(Player player) {
        if (player == null || closed) return;
        if (ready) apply(player);
        else initialization.thenRun(() -> scheduler.runSync(() -> {
            if (!closed && player.isOnline()) apply(player);
        }));
    }

    private void apply(Player player) {
        NicknameRecord record = records.get(player.getUniqueId());
        String display = record == null ? player.getName() : record.getNickname();
        player.setDisplayName(display);
        if (record != null) {
            record.setName(player.getName());
            repository.save(record);
        }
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

    public void shutdown() {
        if (closed) return;
        closed = true;
        ready = false;
        records.clear();
    }
}
