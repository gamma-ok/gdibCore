package me.gdib.core.modules.koth.service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.kernel.ModuleContext;
import me.gdib.core.modules.koth.model.KothDefinition;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.koth.storage.KothRewardDeliveryJournal;
import java.util.function.Consumer;

/**
 * Distributes KoTH rewards and persists overflow for explicit player claiming.
 */
public final class KothRewardService {
	private static final String PREFIX = "koth:pending:";
	private final ModuleContext context;
	private final StorageManager storage;
	private final KothRewardDeliveryJournal journal;
	private final Map<UUID, LinkedHashMap<String, Pending>> pending = new LinkedHashMap<>();
	private final Set<String> lockedClaims = new HashSet<>();
	private final Set<String> activeClaims = new HashSet<>();
	private boolean ready;
	private final java.util.concurrent.atomic.AtomicLong writeSequence = new java.util.concurrent.atomic.AtomicLong();

	public KothRewardService(ModuleContext context) {
		this.context = context;
		storage = context.getService(StorageManager.class);
		journal = new KothRewardDeliveryJournal(storage);
	}

	public CompletableFuture<Void> load() {
		return storage.loadAll(PREFIX).thenCombine(journal.loadAll(), (rows, journalEntries) -> {
			CompletableFuture<Void> completed = new CompletableFuture<>();
			try {
				Bukkit.getScheduler().runTask(context.getPlugin(), () -> {
					Map<UUID, LinkedHashMap<String, Pending>> loaded = new LinkedHashMap<>();
					for (Map.Entry<String, String> row : rows.entrySet()) {
						try {
							UUID id = UUID.fromString(row.getKey().substring(PREFIX.length()));
							YamlConfiguration y = new YamlConfiguration();
							y.loadFromString(row.getValue());
							LinkedHashMap<String, Pending> list = new LinkedHashMap<>();
							org.bukkit.configuration.ConfigurationSection section = y
									.getConfigurationSection("rewards");
							if (section != null)
								for (String key : section.getKeys(false)) {
									ItemStack item = y.getItemStack("rewards." + key + ".item");
									long created = y.getLong("rewards." + key + ".created-at");
									long expires = y.getLong("rewards." + key + ".expires-at");
									if (item != null && item.getType() != org.bukkit.Material.AIR)
										list.put(key, new Pending(key, item, created, expires));
								}
							if (!list.isEmpty())
								loaded.put(id, list);
						} catch (Exception ex) {
							context.getPlugin().getLogger()
									.warning("[KoTH] Skipping malformed pending reward record: " + row.getKey());
						}
					}
					pending.clear();
					pending.putAll(loaded);
					lockedClaims.clear();
					activeClaims.clear();
					Set<UUID> changed = new HashSet<>();
					List<KothRewardDeliveryJournal.Entry> recoverable = new ArrayList<>();
					for (KothRewardDeliveryJournal.Entry entry : journalEntries) {
						if (entry.getPlayerId() == null || entry.getRewardId() == null) {
							context.getPlugin().getLogger()
									.severe("[KoTH] A malformed delivery journal entry requires manual review: "
											+ entry.getKey());
							continue;
						}
						String claimKey = entry.getPlayerId() + ":" + entry.getRewardId();
						if (entry.getState() == KothRewardDeliveryJournal.State.COMPLETED) {
							LinkedHashMap<String, Pending> playerRewards = pending.get(entry.getPlayerId());
							if (playerRewards != null && playerRewards.remove(entry.getRewardId()) != null) {
								if (playerRewards.isEmpty())
									pending.remove(entry.getPlayerId());
								changed.add(entry.getPlayerId());
							}
						} else if (entry.getState() == KothRewardDeliveryJournal.State.IN_PROGRESS
								&& entry.getStepState() == KothRewardDeliveryJournal.StepState.COMPLETED) {
							recoverable.add(entry);
						} else if (entry.getState() == KothRewardDeliveryJournal.State.IN_PROGRESS
								|| entry.getState() == KothRewardDeliveryJournal.State.NEEDS_REVIEW) {
							lockedClaims.add(claimKey);
							context.getPlugin().getLogger().warning("[KoTH] Claim " + claimKey
									+ " was interrupted and requires manual review; it will not be replayed automatically.");
						}
					}
					ready = true;
					for (UUID player : changed)
						persist(player);
					for (KothRewardDeliveryJournal.Entry entry : recoverable) {
						String claimKey = entry.getPlayerId() + ":" + entry.getRewardId();
						CompletableFuture<KothRewardDeliveryJournal.Entry> recovery = journal.complete(entry);
						track("journal recovery", recovery);
						recovery.whenComplete((ignored, error) -> runMain(() -> {
							if (error != null) {
								lockedClaims.add(claimKey);
								context.getPlugin().getLogger().warning("[KoTH] Could not finalize recovered claim "
										+ claimKey + ": " + error.getMessage());
							} else
								removePending(entry.getPlayerId(), entry.getRewardId());
						}));
					}
					completed.complete(null);
				});
			} catch (RuntimeException schedulingError) {
				completed.completeExceptionally(schedulingError);
			}
			return completed;
		}).thenCompose(future -> future);
	}

	public boolean isReady() {
		return ready;
	}

	public boolean isClaimEnabled() {
		return context.getModuleConfig().getConfig().getBoolean("rewards.claim.enabled", false);
	}

	public void distribute(Player winner, KothDefinition koth) {
		if (winner == null || !winner.isOnline() || koth == null)
			return;
		List<Player> recipients = new ArrayList<>();
		recipients.add(winner);
		ClanService clans = context.getOptionalService(ClanService.class).orElse(null);
		Clan clan = clans == null ? null : clans.getClanByMember(winner.getUniqueId()).orElse(null);
		boolean distribute = context.getModuleConfig().getConfig().getBoolean("rewards.distribute-to-clan", false);
		if (distribute && clan != null) {
			for (UUID id : clan.getMembers().keySet()) {
				Player member = Bukkit.getPlayer(id);
				if (member != null && member.isOnline()
						&& recipients.stream().noneMatch(p -> p.getUniqueId().equals(id)))
					recipients.add(member);
			}
		}
		List<?> configured = koth.getYaml().getList("rewards.items", Collections.emptyList());
		for (Player recipient : recipients) {
			for (Object raw : configured)
				if (raw instanceof ItemStack) {
					ItemStack item = ((ItemStack) raw).clone();
					if (!canFit(recipient, item)) {
						if (context.getModuleConfig().getConfig().getBoolean("rewards.claim.enabled", false))
							store(recipient.getUniqueId(), item);
						else
							recipient.getWorld().dropItemNaturally(recipient.getLocation(), item);
					} else
						recipient.getInventory().addItem(item);
				}
			if (recipient.isOnline()) {
				org.bukkit.configuration.ConfigurationSection commands = koth.getYaml()
						.getConfigurationSection("rewards.commands");
				if (commands != null)
					for (String id : commands.getKeys(false)) {
						String command = commands.getString(id);
						if (command == null || command.trim().isEmpty())
							continue;
						command = command.replace("%winner%", winner.getName()).replace("%player%", recipient.getName())
								.replace("%clan%", clan == null ? "" : clan.getName())
								.replace("%koth%", koth.getName());
						if (!executeEconomyGive(command, recipient))
							Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
									command.startsWith("/") ? command.substring(1) : command);
					}
			}
		}
	}

	private boolean executeEconomyGive(String command, Player recipient) {
		String normalized = command == null ? "" : command.trim();
		java.util.regex.Matcher matcher = java.util.regex.Pattern
				.compile("(?i)^/?eco\\s+give\\s+(\\S+)\\s+([0-9]+(?:\\.[0-9]+)?)$").matcher(normalized);
		if (!matcher.matches())
			return false;
		try {
			String targetName = matcher.group(1);
			double amount = Double.parseDouble(matcher.group(2));
			Player target = Bukkit.getPlayerExact(targetName);
			if (target == null || !target.isOnline())
				return false;
			me.gdib.core.economy.EconomyService economy = context
					.getOptionalService(me.gdib.core.economy.EconomyService.class).orElse(null);
			if (economy instanceof me.gdib.core.economy.EconomyManager) {
				me.gdib.core.economy.EconomyResult result = ((me.gdib.core.economy.EconomyManager) economy)
						.adminGive(null, target.getUniqueId(), target.getName(), amount);
				if (result.isSuccess())
					return true;
				context.getPlugin().getLogger().warning(
						"[KoTH] Internal economy reward failed for " + recipient.getName() + ": " + result.getStatus());
			}
		} catch (NumberFormatException exception) {
			context.getPlugin().getLogger().warning("[KoTH] Invalid economy reward amount in command: " + command);
		}
		return false;
	}

	private boolean canFit(Player player, ItemStack item) {
		org.bukkit.inventory.Inventory simulation = Bukkit.createInventory(null, 36);
		ItemStack[] contents = player.getInventory().getContents();
		for (int slot = 0; slot < Math.min(36, contents.length); slot++)
			simulation.setItem(slot, contents[slot] == null ? null : contents[slot].clone());
		return simulation.addItem(item.clone()).isEmpty();
	}

	private void store(UUID player, ItemStack item) {
		if (!ready) {
			context.getPlugin().getLogger()
					.warning("[KoTH] Pending reward storage is not ready; dropping overflow instead.");
			Player online = Bukkit.getPlayer(player);
			if (online != null)
				online.getWorld().dropItemNaturally(online.getLocation(), item);
			return;
		}
		long now = System.currentTimeMillis();
		long expiration = context.getModuleConfig().getConfig().getLong("rewards.claim.expiration", 1800L) * 1000L;
		String id = UUID.randomUUID().toString();
		pending.computeIfAbsent(player, k -> new LinkedHashMap<>()).put(id,
				new Pending(id, item.clone(), now, now + expiration));
		persist(player);
	}

	public List<Pending> getPending(UUID player) {
		expire();
		Map<String, Pending> rows = pending.get(player);
		return rows == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(rows.values()));
	}

	public void claim(Player player, String rewardId, Consumer<Boolean> callback) {
		if (player == null || rewardId == null || !ready) {
			callback.accept(false);
			return;
		}
		UUID playerId = player.getUniqueId();
		String claimKey = playerId + ":" + rewardId;
		LinkedHashMap<String, Pending> rows = pending.get(playerId);
		Pending reward = rows == null ? null : rows.get(rewardId);
		if (reward == null || lockedClaims.contains(claimKey) || activeClaims.contains(claimKey)
				|| !canFit(player, reward.item)) {
			callback.accept(false);
			return;
		}
		activeClaims.add(claimKey);
		CompletableFuture<KothRewardDeliveryJournal.Entry> begin = journal.begin(playerId, rewardId);
		track("journal begin", begin);
		begin.whenComplete((entry, error) -> runMain(() -> {
			if (error != null) {
				finishClaim(claimKey, callback, false);
				return;
			}
			if (entry.getState() == KothRewardDeliveryJournal.State.COMPLETED) {
				removePending(playerId, rewardId);
				finishClaim(claimKey, callback, false);
				return;
			}
			if (entry.getState() != KothRewardDeliveryJournal.State.PREPARED
					|| entry.getStepState() != KothRewardDeliveryJournal.StepState.PENDING) {
				lockedClaims.add(claimKey);
				finishClaim(claimKey, callback, false);
				return;
			}
			if (!player.isOnline() || !canFit(player, reward.item)) {
				finishClaim(claimKey, callback, false);
				return;
			}
			CompletableFuture<KothRewardDeliveryJournal.Entry> started = journal.markStarted(entry);
			track("journal start", started);
			started.whenComplete((startedEntry, startError) -> runMain(() -> {
				if (startError != null) {
					finishClaim(claimKey, callback, false);
					return;
				}
				if (!player.isOnline() || !canFit(player, reward.item)) {
					CompletableFuture<KothRewardDeliveryJournal.Entry> reset = journal.resetPrepared(startedEntry);
					track("journal reset", reset);
					reset.whenComplete((ignored, resetError) -> runMain(() -> finishClaim(claimKey, callback, false)));
					return;
				}
				Map<Integer, ItemStack> leftovers = player.getInventory().addItem(reward.item.clone());
				if (!leftovers.isEmpty()) {
					lockedClaims.add(claimKey);
					CompletableFuture<KothRewardDeliveryJournal.Entry> review = journal.requireReview(startedEntry,
							"Inventory accepted only part of the reward stack.");
					track("journal review", review);
					review.whenComplete(
							(ignored, reviewError) -> runMain(() -> finishClaim(claimKey, callback, false)));
					return;
				}
				CompletableFuture<KothRewardDeliveryJournal.Entry> completed = journal.markCompleted(startedEntry)
						.thenCompose(journal::complete);
				track("journal complete", completed);
				completed.whenComplete((done, completeError) -> runMain(() -> {
					if (completeError != null) {
						lockedClaims.add(claimKey);
						context.getPlugin().getLogger()
								.severe("[KoTH] Item delivered but journal completion failed for " + claimKey
										+ "; automatic replay is blocked.");
						finishClaim(claimKey, callback, false);
						return;
					}
					removePending(playerId, rewardId);
					finishClaim(claimKey, callback, true);
				}));
			}));
		}));
	}

	private void finishClaim(String key, Consumer<Boolean> callback, boolean success) {
		activeClaims.remove(key);
		callback.accept(success);
	}

	private void removePending(UUID playerId, String rewardId) {
		LinkedHashMap<String, Pending> rows = pending.get(playerId);
		if (rows == null)
			return;
		rows.remove(rewardId);
		if (rows.isEmpty())
			pending.remove(playerId);
		persist(playerId);
	}

	private void runMain(Runnable task) {
		try {
			context.runSync(task);
		} catch (RuntimeException exception) {
			context.getPlugin().getLogger()
					.warning("[KoTH] Could not resume reward claim on the main thread: " + exception.getMessage());
		}
	}

	private void track(String name, CompletableFuture<?> future) {
		context.trackShutdownTask("KoTH " + name + " #" + writeSequence.incrementAndGet(), future);
	}

	public void expire() {
		long now = System.currentTimeMillis();
		for (UUID player : new ArrayList<>(pending.keySet())) {
			LinkedHashMap<String, Pending> rows = pending.get(player);
			if (rows == null)
				continue;
			int before = rows.size();
			rows.values().removeIf(
					r -> r.expiresAt > 0 && now >= r.expiresAt && !lockedClaims.contains(player + ":" + r.id));
			if (rows.size() != before) {
				if (rows.isEmpty())
					pending.remove(player);
				persist(player);
			}
		}
	}

	private void persist(UUID player) {
		LinkedHashMap<String, Pending> rows = pending.get(player);
		if (rows == null || rows.isEmpty()) {
			CompletableFuture<Void> deleted = storage.delete(PREFIX + player);
			context.trackShutdownTask("KoTH pending reward deletion #" + writeSequence.incrementAndGet(), deleted);
			deleted.whenComplete((ignored, error) -> {
				if (error != null)
					context.getPlugin().getLogger().severe(
							"[KoTH] Could not delete pending reward record for " + player + ": " + error.getMessage());
			});
			return;
		}
		YamlConfiguration y = new YamlConfiguration();
		for (Pending r : rows.values()) {
			y.set("rewards." + r.id + ".item", r.item);
			y.set("rewards." + r.id + ".created-at", r.createdAt);
			y.set("rewards." + r.id + ".expires-at", r.expiresAt);
		}
		CompletableFuture<Void> future = storage.save(PREFIX + player, y.saveToString());
		context.trackShutdownTask("KoTH pending reward save #" + writeSequence.incrementAndGet(), future);
		future.whenComplete((ignored, error) -> {
			if (error != null)
				context.getPlugin().getLogger()
						.severe("[KoTH] Could not persist pending rewards for " + player + ": " + error.getMessage());
		});
	}

	public static final class Pending {
		public final String id;
		public final ItemStack item;
		public final long createdAt, expiresAt;

		private Pending(String id, ItemStack item, long created, long expires) {
			this.id = id;
			this.item = item;
			createdAt = created;
			expiresAt = expires;
		}
	}
}
