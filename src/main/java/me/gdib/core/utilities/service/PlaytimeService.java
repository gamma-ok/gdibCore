package me.gdib.core.utilities.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.common.scheduler.SchedulerManager;
import me.gdib.core.utilities.storage.PlaytimeRepository;
import me.gdib.core.utilities.storage.PlaytimeRepository.PlaytimeRecord;

/** Tracks persistent playtime independently of the Statistic module. */
public final class PlaytimeService {
	private final PlaytimeRepository repository;
	private final SchedulerManager scheduler;
	private final Map<UUID, PlaytimeRecord> records = new LinkedHashMap<>();
	private final Map<UUID, Long> sessionStartedAt = new HashMap<>();
	private final Map<UUID, Long> pendingSeconds = new HashMap<>();
	private final Map<UUID, String> pendingNames = new HashMap<>();
	private final List<java.util.function.Consumer<UUID>> changeListeners = new ArrayList<>();
	private List<LeaderboardEntry> leaderboardCache = Collections.emptyList();
	private long leaderboardCacheAt;
	private static final long LEADERBOARD_CACHE_MILLIS = 1000L;
	private final CompletableFuture<Void> initialization = new CompletableFuture<>();
	private CompletableFuture<Map<UUID, PlaytimeRecord>> initialLoad;
	private boolean ready;
	private boolean shuttingDown;
	private boolean closed;
	private CompletableFuture<Void> shutdownFuture;

	public PlaytimeService(StorageManager storage, SchedulerManager scheduler) {
		this.repository = new PlaytimeRepository(storage);
		this.scheduler = scheduler;
	}

	public synchronized CompletableFuture<Void> initialize() {
		if (initialLoad != null)
			return initialization;
		if (closed || shuttingDown) {
			initialization.completeExceptionally(new IllegalStateException("Playtime service is shutting down."));
			return initialization;
		}

		long now = System.currentTimeMillis();
		for (Player player : Bukkit.getOnlinePlayers()) {
			sessionStartedAt.put(player.getUniqueId(), now);
			pendingNames.put(player.getUniqueId(), player.getName());
		}

		initialLoad = repository.migrateLegacy().thenCompose(migrated -> {
			if (migrated > 0) {
				Bukkit.getLogger().info("[Utilities] Migrated playtime records for " + migrated + " players.");
			}
			return repository.loadAll();
		});

		initialLoad.whenComplete((loaded, error) -> {
			try {
				scheduler.runSync(() -> {
					if (closed || shuttingDown) {
						initialization.completeExceptionally(new IllegalStateException("Playtime service was closed."));
						return;
					}
					if (error != null) {
						initialization.completeExceptionally(error);
						return;
					}
					records.clear();
					records.putAll(loaded);
					invalidateLeaderboardCache();
					for (Map.Entry<UUID, String> entry : pendingNames.entrySet()) {
						PlaytimeRecord record = records.computeIfAbsent(entry.getKey(),
								id -> new PlaytimeRecord(id, entry.getValue(), 0L));
						record.setName(entry.getValue());
					}
					for (Map.Entry<UUID, Long> entry : pendingSeconds.entrySet()) {
						PlaytimeRecord record = records.computeIfAbsent(entry.getKey(),
								id -> new PlaytimeRecord(id, pendingNames.getOrDefault(id, "Unknown"), 0L));
						record.addSeconds(entry.getValue());
						persist(record);
					}
					pendingSeconds.clear();
					pendingNames.clear();
					ready = true;
					initialization.complete(null);
				});
			} catch (RuntimeException schedulingError) {
				initialization.completeExceptionally(schedulingError);
			}
		});
		return initialization;
	}

	public CompletableFuture<Void> getInitializationFuture() {
		return initialization;
	}

	public boolean isReady() {
		return ready && !shuttingDown && !closed;
	}

	public void onJoin(Player player) {
		if (player == null || closed || shuttingDown)
			return;
		sessionStartedAt.putIfAbsent(player.getUniqueId(), System.currentTimeMillis());
		pendingNames.put(player.getUniqueId(), player.getName());
		if (ready) {
			PlaytimeRecord record = records.computeIfAbsent(player.getUniqueId(),
					id -> new PlaytimeRecord(id, player.getName(), 0L));
			record.setName(player.getName());
			pendingNames.remove(player.getUniqueId());
			invalidateLeaderboardCache();
			persist(record);
		}
	}

	public void onQuit(Player player) {
		if (player == null || closed || shuttingDown)
			return;
		UUID id = player.getUniqueId();
		Long started = sessionStartedAt.remove(id);
		if (started != null) {
			long elapsed = Math.max(0L, (System.currentTimeMillis() - started) / 1000L);
			if (ready) {
				PlaytimeRecord record = records.computeIfAbsent(id,
						key -> new PlaytimeRecord(key, player.getName(), 0L));
				record.setName(player.getName());
				record.addSeconds(elapsed);
				invalidateLeaderboardCache();
				persist(record);
			} else if (elapsed > 0L) {
				pendingSeconds.merge(id, elapsed, PlaytimeService::safeAdd);
				pendingNames.put(id, player.getName());
			}
		}
	}

	public long getSeconds(UUID id) {
		if (!isReady() || id == null)
			return 0L;
		PlaytimeRecord record = records.get(id);
		long total = record == null ? 0L : record.getSeconds();
		Long started = sessionStartedAt.get(id);
		if (started != null)
			total = safeAdd(total, Math.max(0L, (System.currentTimeMillis() - started) / 1000L));
		return total;
	}

	/**
	 * Administratively changes accumulated playtime while preserving the active session.
	 * The session is rebased at the mutation instant so elapsed seconds are never counted twice.
	 */
	public synchronized long modifyPlaytime(UUID id, String name, String operation, long amountSeconds) {
		if (!isReady()) throw new IllegalStateException("Playtime data is not ready.");
		if (id == null || operation == null || amountSeconds < 0L)
			throw new IllegalArgumentException("Invalid playtime mutation.");

		long now = System.currentTimeMillis();
		PlaytimeRecord record = records.computeIfAbsent(id,
				key -> new PlaytimeRecord(key, name, 0L));
		if (name != null && !name.isEmpty()) record.setName(name);

		long current = getSeconds(id);
		long updated;
		switch (operation.toLowerCase(java.util.Locale.ROOT)) {
		case "set":
			updated = amountSeconds;
			break;
		case "add":
			updated = safeAdd(current, amountSeconds);
			break;
		case "remove":
			updated = Math.max(0L, current - Math.min(current, amountSeconds));
			break;
		default:
			throw new IllegalArgumentException("Unsupported playtime operation.");
		}

		// Store the complete total and restart the active-session clock from now.
		record = new PlaytimeRecord(id, record.getName(), updated);
		records.put(id, record);
		if (sessionStartedAt.containsKey(id)) sessionStartedAt.put(id, now);
		pendingSeconds.remove(id);
		pendingNames.remove(id);
		invalidateLeaderboardCache();
		persist(record);
		for (java.util.function.Consumer<UUID> listener : new ArrayList<>(changeListeners)) {
			try { listener.accept(id); } catch (RuntimeException ignored) { }
		}
		return updated;
	}

	public synchronized void addChangeListener(java.util.function.Consumer<UUID> listener) {
		if (listener != null && !changeListeners.contains(listener)) changeListeners.add(listener);
	}

	public synchronized void removeChangeListener(java.util.function.Consumer<UUID> listener) {
		changeListeners.remove(listener);
	}

	public static String formatDuration(long seconds) { return format(seconds); }

	public String getFormattedPlaytime(UUID id) {
		return format(getSeconds(id));
	}

	/**
	 * Returns one position from the global playtime leaderboard. Active sessions
	 * are included, and the cached snapshot is refreshed at most once per second.
	 */
	public String getLeaderboardPlaceholder(int position, String field) {
		if (!isReady() || position < 1 || position > 10)
			return "name".equals(field) ? "---" : "0s";

		List<LeaderboardEntry> leaderboard = getLeaderboardSnapshot();
		if (position > leaderboard.size())
			return "name".equals(field) ? "---" : "0s";

		LeaderboardEntry entry = leaderboard.get(position - 1);
		if ("name".equals(field))
			return entry.name;
		if ("value".equals(field))
			return format(entry.seconds);
		return "0s";
	}

	private synchronized List<LeaderboardEntry> getLeaderboardSnapshot() {
		long now = System.currentTimeMillis();
		if (now - leaderboardCacheAt < LEADERBOARD_CACHE_MILLIS)
			return leaderboardCache;

		List<LeaderboardEntry> snapshot = new ArrayList<>();
		for (PlaytimeRecord record : records.values()) {
			long seconds = getSeconds(record.getUniqueId());
			if (seconds > 0L)
				snapshot.add(new LeaderboardEntry(record.getUniqueId(), record.getName(), seconds));
		}
		snapshot.sort(Comparator.comparingLong((LeaderboardEntry entry) -> entry.seconds).reversed()
				.thenComparing(entry -> entry.name, String.CASE_INSENSITIVE_ORDER)
				.thenComparing(entry -> entry.uniqueId.toString()));
		leaderboardCache = Collections.unmodifiableList(snapshot);
		leaderboardCacheAt = now;
		return leaderboardCache;
	}

	private synchronized void invalidateLeaderboardCache() {
		leaderboardCacheAt = 0L;
	}

	private static final class LeaderboardEntry {
		private final UUID uniqueId;
		private final String name;
		private final long seconds;

		private LeaderboardEntry(UUID uniqueId, String name, long seconds) {
			this.uniqueId = uniqueId;
			this.name = name == null || name.isEmpty() ? "Unknown" : name;
			this.seconds = seconds;
		}
	}

	public UUID findPlayerIdByName(String name) {
		if (!isReady() || name == null)
			return null;
		for (PlaytimeRecord record : records.values()) {
			if (record.getName().equalsIgnoreCase(name))
				return record.getUniqueId();
		}
		return null;
	}

	public String getFormattedPlaytime(Player player) {
		return player == null ? "0s" : getFormattedPlaytime(player.getUniqueId());
	}

	public void saveSnapshots() {
		if (!isReady() || shuttingDown)
			return;
		for (UUID id : new ArrayList<>(sessionStartedAt.keySet())) {
			Long started = sessionStartedAt.get(id);
			if (started == null)
				continue;
			long elapsed = Math.max(0L, (System.currentTimeMillis() - started) / 1000L);
			if (elapsed <= 0L)
				continue;
			PlaytimeRecord record = records.computeIfAbsent(id,
					key -> new PlaytimeRecord(key, Bukkit.getOfflinePlayer(key).getName(), 0L));
			record.addSeconds(elapsed);
			persist(record);
			sessionStartedAt.put(id, started + elapsed * 1000L);
		}
	}

	private void persist(PlaytimeRecord record) {
		persistAsync(record).exceptionally(error -> {
			Bukkit.getLogger().severe(
					"[Utilities] Could not save playtime for " + record.getUniqueId() + ": " + rootMessage(error));
			return null;
		});
	}

	private CompletableFuture<Void> persistAsync(PlaytimeRecord record) {
		return repository.save(record);
	}

	/**
	 * Saves one final snapshot and exposes completion to the core shutdown
	 * coordinator.
	 */
	public synchronized CompletableFuture<Void> shutdown() {
		if (shutdownFuture != null)
			return shutdownFuture;
		if (closed)
			return CompletableFuture.completedFuture(null);

		shuttingDown = true;
		if (!ready) {
			shutdownFuture = shutdownBeforeInitialization();
			return shutdownFuture;
		}

		shutdownFuture = shutdownReady();
		return shutdownFuture;
	}

	/**
	 * Initialization completion normally needs the Bukkit main thread. During
	 * plugin shutdown that thread cannot be blocked waiting for a scheduled
	 * callback, so persist from the async load snapshot and the session deltas
	 * captured synchronously here instead.
	 */
	private CompletableFuture<Void> shutdownBeforeInitialization() {
		long now = System.currentTimeMillis();
		for (Map.Entry<UUID, Long> entry : new ArrayList<>(sessionStartedAt.entrySet())) {
			long elapsed = Math.max(0L, (now - entry.getValue()) / 1000L);
			if (elapsed > 0L) {
				pendingSeconds.merge(entry.getKey(), elapsed, PlaytimeService::safeAdd);
			}
		}

		Map<UUID, Long> secondsSnapshot = new HashMap<>(pendingSeconds);
		Map<UUID, String> namesSnapshot = new HashMap<>(pendingNames);
		CompletableFuture<Map<UUID, PlaytimeRecord>> load = initialLoad;

		closed = true;
		ready = false;
		sessionStartedAt.clear();
		pendingSeconds.clear();
		pendingNames.clear();

		if (load == null) {
			return CompletableFuture
					.failedFuture(new IllegalStateException("Playtime initialization was never started."));
		}

		return load.thenCompose(loaded -> {
			Map<UUID, PlaytimeRecord> finalRecords = new LinkedHashMap<>(loaded);
			for (Map.Entry<UUID, String> entry : namesSnapshot.entrySet()) {
				PlaytimeRecord record = finalRecords.computeIfAbsent(entry.getKey(),
						id -> new PlaytimeRecord(id, entry.getValue(), 0L));
				record.setName(entry.getValue());
			}
			for (Map.Entry<UUID, Long> entry : secondsSnapshot.entrySet()) {
				PlaytimeRecord record = finalRecords.computeIfAbsent(entry.getKey(),
						id -> new PlaytimeRecord(id, namesSnapshot.getOrDefault(id, "Unknown"), 0L));
				record.addSeconds(entry.getValue());
			}

			CompletableFuture<?>[] saves = finalRecords.values().stream().map(repository::save)
					.toArray(CompletableFuture[]::new);
			return CompletableFuture.allOf(saves);
		});
	}

	private CompletableFuture<Void> shutdownReady() {
		long now = System.currentTimeMillis();
		for (Map.Entry<UUID, Long> entry : new ArrayList<>(sessionStartedAt.entrySet())) {
			long elapsed = Math.max(0L, (now - entry.getValue()) / 1000L);
			if (elapsed <= 0L)
				continue;
			PlaytimeRecord record = records.computeIfAbsent(entry.getKey(),
					key -> new PlaytimeRecord(key, pendingNames.getOrDefault(key, "Unknown"), 0L));
			record.addSeconds(elapsed);
		}

		closed = true;
		ready = false;
		sessionStartedAt.clear();
		pendingSeconds.clear();
		pendingNames.clear();

		CompletableFuture<?>[] saves = records.values().stream().map(repository::save)
				.toArray(CompletableFuture[]::new);
		return CompletableFuture.allOf(saves);
	}

	private static String rootMessage(Throwable error) {
		Throwable cause = error;
		while ((cause instanceof CompletionException || cause.getCause() != null) && cause.getCause() != null) {
			cause = cause.getCause();
		}
		return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
	}

	private static String format(long totalSeconds) {
		long remaining = Math.max(0L, totalSeconds);
		long days = remaining / 86400L;
		long hours = (remaining % 86400L) / 3600L;
		long minutes = (remaining % 3600L) / 60L;
		long seconds = remaining % 60L;
		if (days == 0L && hours == 0L && minutes == 0L)
			return seconds + "s";
		StringBuilder result = new StringBuilder();
		if (days > 0L)
			result.append(days).append("d ");
		if (hours > 0L || days > 0L)
			result.append(hours).append("h ");
		result.append(minutes).append("m ").append(seconds).append("s");
		return result.toString();
	}

	private static long safeAdd(long first, long second) {
		return Long.MAX_VALUE - first < second ? Long.MAX_VALUE : first + second;
	}
}
