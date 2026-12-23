package me.gdib.core.economy;

import java.util.UUID;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.common.message.MessageManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import me.gdib.core.economy.model.EconomyAccountEntry;
import me.gdib.core.economy.storage.EconomyHistoryRepository;
import me.gdib.core.economy.vault.VaultEconomyRegistration;

/**
 * Selects the configured economy backend and manages optional Vault
 * integration.
 */
public final class EconomyManager implements EconomyService, Listener {
	public enum Mode {
		DEFAULT, VAULT
	}

	private static final String VAULT_PLUGIN = "Vault";
	private static final String VAULT_ADAPTER = "me.gdib.core.economy.vault.VaultEconomyProvider";

	private final JavaPlugin plugin;
	private final Mode mode;
	private final EconomyService internalProvider;
	private final EconomyHistoryRepository historyRepository;
	private final double startingBalance;
	private final MessageManager messages;
	private volatile EconomyService activeProvider;
	private VaultEconomyRegistration vaultRegistration;
	private boolean started;

	public EconomyManager(JavaPlugin plugin, StorageManager storage, String configuredMode, double startingBalance, MessageManager messages) {
		if (plugin == null || storage == null)
			throw new IllegalArgumentException("Plugin and storage cannot be null");
		this.plugin = plugin;
		this.messages = messages;
		Mode selected;
		try {
			selected = Mode.valueOf(
					configuredMode == null ? "DEFAULT" : configuredMode.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (IllegalArgumentException exception) {
			selected = Mode.DEFAULT;
			plugin.getLogger().warning("Invalid economy-system value. Falling back to DEFAULT.");
		}
		this.mode = selected;
		this.startingBalance = Double.isFinite(startingBalance) && startingBalance >= 0.0D ? startingBalance : 0.0D;
		this.internalProvider = new InternalEconomyProvider(storage);
		this.historyRepository = new EconomyHistoryRepository(storage, plugin.getLogger());
		this.activeProvider = mode == Mode.DEFAULT ? internalProvider : null;
	}

	public synchronized void start() {
		if (started)
			return;
		started = true;
		plugin.getServer().getPluginManager().registerEvents(this, plugin);
		if (mode == Mode.DEFAULT) {
			for (Map.Entry<UUID, String> account : getInternalProvider().getAccountNames().entrySet()) {
				rememberPlayer(account.getKey(), account.getValue());
			}
		}
		for (org.bukkit.entity.Player player : plugin.getServer().getOnlinePlayers())
			rememberPlayer(player.getUniqueId(), player.getName());
		refreshVault();
		for (org.bukkit.entity.Player player : plugin.getServer().getOnlinePlayers())
			ensureJoinAccount(player.getUniqueId(), player.getName());
		if (mode == Mode.DEFAULT)
			plugin.getLogger().info("Economy mode: DEFAULT (gdibCore internal economy).");
		else
			plugin.getLogger().info("Economy mode: VAULT (external provider required).");
	}

	public synchronized void shutdown() {
		if (!started)
			return;
		org.bukkit.event.HandlerList.unregisterAll(this);
		unregisterVaultExport();
		activeProvider = null;
		started = false;
	}

	@EventHandler
	public void onPlayerJoin(PlayerJoinEvent event) {
		rememberPlayer(event.getPlayer().getUniqueId(), event.getPlayer().getName());
		ensureJoinAccount(event.getPlayer().getUniqueId(), event.getPlayer().getName());
	}

	/**
	 * Ensures a joining player has an account and grants starting funds only
	 * when that account did not exist before this join.
	 */
	private synchronized void ensureJoinAccount(UUID id, String name) {
		if (id == null)
			return;
		if (mode == Mode.DEFAULT) {
			if (!getInternalProvider().createAccount(id, name, startingBalance))
				plugin.getLogger().warning("Could not initialize economy account for " + name + ".");
			return;
		}
		EconomyService provider = current();
		if (provider == null || !provider.isAvailable()) {
			plugin.getLogger().warning("Could not initialize economy account for " + name
					+ ": Vault provider is not available yet.");
			return;
		}
		boolean existed = provider.hasAccount(id);
		if (!existed && provider.createAccount(id) && startingBalance > 0.0D) {
			EconomyResult result = provider.deposit(id, startingBalance);
			if (!result.isSuccess())
				plugin.getLogger().warning("Could not grant starting balance to " + name + " through Vault.");
		}
	}

	@EventHandler
	public void onPluginEnable(PluginEnableEvent event) {
		if (event.getPlugin() == plugin)
			return;
		refreshVault();
		if (mode == Mode.VAULT && isAvailable()) {
			for (org.bukkit.entity.Player player : plugin.getServer().getOnlinePlayers())
				ensureJoinAccount(player.getUniqueId(), player.getName());
		}
	}

	@EventHandler
	public void onPluginDisable(PluginDisableEvent event) {
		if (event.getPlugin() == plugin)
			return;
		if (VAULT_PLUGIN.equalsIgnoreCase(event.getPlugin().getName()))
			unregisterVaultExport();
		plugin.getServer().getScheduler().runTask(plugin, this::refreshVault);
	}

	private synchronized void refreshVault() {
		if (!started)
			return;
		boolean vaultPresent = plugin.getServer().getPluginManager().getPlugin(VAULT_PLUGIN) != null;
		if (mode == Mode.DEFAULT) {
			activeProvider = internalProvider;
			if (vaultPresent) {
				if (vaultRegistration == null) {
					vaultRegistration = new VaultEconomyRegistration(plugin, this);
					if (!vaultRegistration.register())
						vaultRegistration = null;
				}
			} else
				unregisterVaultExport();
			return;
		}
		if (!vaultPresent) {
			activeProvider = null;
			plugin.getLogger()
					.warning("Economy mode is VAULT, but Vault is not installed. Economic operations are disabled.");
			return;
		}
		try {
			Class<?> bridge = Class.forName(VAULT_ADAPTER, true, plugin.getClass().getClassLoader());
			Object instance = bridge.getConstructor(JavaPlugin.class).newInstance(plugin);
			EconomyService discovered = (EconomyService) instance;
			if (!discovered.isAvailable()) {
				activeProvider = null;
				plugin.getLogger().warning("Vault is installed, but no external economy provider is registered.");
				return;
			}
			activeProvider = discovered;
			plugin.getLogger()
					.info("Connected to external economy provider through Vault: " + discovered.getProviderName());
		} catch (ReflectiveOperationException | RuntimeException exception) {
			activeProvider = null;
			plugin.getLogger().log(Level.WARNING, "Could not connect to the Vault economy provider.", exception);
		}
	}

	private void unregisterVaultExport() {
		if (vaultRegistration != null) {
			vaultRegistration.unregister();
			vaultRegistration = null;
		}
	}

	public Mode getMode() {
		return mode;
	}

	public InternalEconomyProvider getInternalProvider() {
		return (InternalEconomyProvider) internalProvider;
	}

	private EconomyService current() {
		return activeProvider;
	}

	@Override
	public boolean isAvailable() {
		EconomyService p = current();
		return p != null && p.isAvailable();
	}

	@Override
	public String getProviderName() {
		EconomyService p = current();
		return p == null ? "Unavailable" : p.getProviderName();
	}

	@Override
	public boolean hasAccount(UUID id) {
		EconomyService p = current();
		return p != null && p.hasAccount(id);
	}

	@Override
	public boolean createAccount(UUID id) {
		EconomyService p = current();
		return p != null && p.createAccount(id);
	}

	public boolean createAccount(UUID id, String name) {
		if (id == null)
			return false;
		rememberPlayer(id, name);
		if (mode == Mode.DEFAULT)
			return getInternalProvider().createAccount(id, name);
		return createAccount(id);
	}

	public void rememberPlayer(UUID id, String name) {
		historyRepository.rememberAccount(id, name);
	}

	/**
	 * Transfers funds and writes one linked history record for the completed
	 * payment.
	 */
	public synchronized EconomyResult transfer(UUID sourceId, String sourceName, UUID targetId, String targetName,
			double amount) {
		if (!isAvailable())
			return EconomyResult.of(EconomyResult.Status.UNAVAILABLE, amount, 0, "Economy unavailable");
		if (sourceId == null || targetId == null || sourceId.equals(targetId))
			return EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT, amount, 0, "Invalid transfer accounts");
		if (!Double.isFinite(amount) || amount <= 0
				|| java.math.BigDecimal.valueOf(amount).scale() > allowedFractionalDigits())
			return EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT, amount, getBalance(sourceId),
					"Invalid amount");
		rememberPlayer(sourceId, sourceName);
		rememberPlayer(targetId, targetName);
		if (mode == Mode.DEFAULT) {
			if (!createAccount(sourceId, sourceName) || !createAccount(targetId, targetName))
				return EconomyResult.of(EconomyResult.Status.PROVIDER_FAILURE, amount, getBalance(sourceId),
						"Could not create transfer accounts");
		} else if (!hasAccount(sourceId) && !createAccount(sourceId)) {
			return EconomyResult.of(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0, "Source account not found");
		}
		EconomyService provider = current();
		EconomyResult withdrawal = provider.withdraw(sourceId, amount);
		if (!withdrawal.isSuccess())
			return withdrawal;
		if (!provider.hasAccount(targetId) && !provider.createAccount(targetId)) {
			EconomyResult refund = provider.deposit(sourceId, amount);
			historyRepository.record(refund.isSuccess() ? "TRANSFER_REFUNDED" : "TRANSFER_REFUND_FAILED", sourceId,
					targetId, amount, refund.getBalance());
			return EconomyResult.of(EconomyResult.Status.PROVIDER_FAILURE, amount, refund.getBalance(),
					"Target account unavailable");
		}
		EconomyResult deposit = provider.deposit(targetId, amount);
		if (!deposit.isSuccess()) {
			EconomyResult refund = provider.deposit(sourceId, amount);
			historyRepository.record(refund.isSuccess() ? "TRANSFER_REFUNDED" : "TRANSFER_REFUND_FAILED", sourceId,
					targetId, amount, refund.getBalance());
			return EconomyResult.of(EconomyResult.Status.PROVIDER_FAILURE, amount, refund.getBalance(),
					refund.isSuccess() ? "Transfer refunded" : "Transfer and refund failed");
		}
		historyRepository.record("TRANSFER", sourceId, targetId, amount, withdrawal.getBalance());
		notifyReceived(targetId, amount, sourceName);
		return EconomyResult.of(EconomyResult.Status.SUCCESS, amount, withdrawal.getBalance(), "");
	}

	@Override
	public List<EconomyAccountEntry> getTopBalances(int limit) {
		List<EconomyAccountEntry> entries = new ArrayList<>();
		if (!isAvailable() || limit <= 0)
			return entries;
		for (Map.Entry<UUID, String> account : historyRepository.loadKnownAccounts().entrySet()) {
			if (!hasAccount(account.getKey()))
				continue;
			double balance = getBalance(account.getKey());
			if (Double.isFinite(balance) && balance >= 0)
				entries.add(new EconomyAccountEntry(account.getKey(), account.getValue(), balance));
		}
		entries.sort(Comparator.comparingDouble(EconomyAccountEntry::getBalance).reversed()
				.thenComparing(EconomyAccountEntry::getName, String.CASE_INSENSITIVE_ORDER));
		if (entries.size() > limit)
			return new ArrayList<>(entries.subList(0, limit));
		return entries;
	}

	public EconomyHistoryRepository getHistoryRepository() {
		return historyRepository;
	}

	public UUID findKnownAccount(String playerName) {
		return historyRepository.findKnownAccount(playerName);
	}

	public String getKnownAccountName(UUID playerId) {
		return historyRepository.getKnownAccountName(playerId);
	}

	public synchronized EconomyResult adminGive(UUID actorId, UUID playerId, String playerName, double amount) {
		if (!isAvailable())
			return EconomyResult.of(EconomyResult.Status.UNAVAILABLE, amount, 0, "Economy unavailable");
		if (playerId == null || !validAdminAmount(amount))
			return EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT, amount, 0, "Invalid amount");
		rememberPlayer(playerId, playerName);
		if (!createAccount(playerId, playerName))
			return EconomyResult.of(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0, "Account could not be created");
		EconomyService provider = current();
		EconomyResult result = provider.deposit(playerId, amount);
		if (result.isSuccess()) {
			historyRepository.record("ADMIN_GIVE", actorId, playerId, amount, result.getBalance());
			notifyReceived(playerId, amount, resolveSenderName(actorId));
		}
		return result;
	}

	public synchronized EconomyResult adminTake(UUID actorId, UUID playerId, double amount) {
		if (!isAvailable())
			return EconomyResult.of(EconomyResult.Status.UNAVAILABLE, amount, 0, "Economy unavailable");
		if (playerId == null || !validAdminAmount(amount))
			return EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT, amount, 0, "Invalid amount");
		EconomyService provider = current();
		if (!provider.hasAccount(playerId))
			return EconomyResult.of(EconomyResult.Status.ACCOUNT_NOT_FOUND, amount, 0, "Account not found");
		EconomyResult result = provider.withdraw(playerId, amount);
		if (result.isSuccess())
			historyRepository.record("ADMIN_TAKE", actorId, playerId, amount, result.getBalance());
		return result;
	}

	public synchronized EconomyResult adminSet(UUID actorId, UUID playerId, String playerName, double targetBalance) {
		if (!isAvailable())
			return EconomyResult.of(EconomyResult.Status.UNAVAILABLE, targetBalance, 0, "Economy unavailable");
		if (playerId == null || !Double.isFinite(targetBalance) || targetBalance < 0
				|| java.math.BigDecimal.valueOf(targetBalance).scale() > allowedFractionalDigits())
			return EconomyResult.of(EconomyResult.Status.INVALID_AMOUNT, targetBalance, 0, "Invalid balance");
		rememberPlayer(playerId, playerName);
		if (!hasAccount(playerId) && !createAccount(playerId, playerName))
			return EconomyResult.of(EconomyResult.Status.ACCOUNT_NOT_FOUND, targetBalance, 0,
					"Account could not be created");
		EconomyService provider = current();
		double previous = provider.getBalance(playerId);
		if (!Double.isFinite(previous) || previous < 0)
			return EconomyResult.of(EconomyResult.Status.PROVIDER_FAILURE, targetBalance, previous,
					"Invalid provider balance");
		java.math.BigDecimal oldValue = java.math.BigDecimal.valueOf(previous).setScale(allowedFractionalDigits(),
				java.math.RoundingMode.HALF_UP);
		java.math.BigDecimal newValue = java.math.BigDecimal.valueOf(targetBalance).setScale(allowedFractionalDigits(),
				java.math.RoundingMode.UNNECESSARY);
		int comparison = newValue.compareTo(oldValue);
		if (comparison == 0)
			return EconomyResult.of(EconomyResult.Status.SUCCESS, 0, previous, "");
		double difference = newValue.subtract(oldValue).abs().doubleValue();
		EconomyResult result = comparison > 0 ? provider.deposit(playerId, difference)
				: provider.withdraw(playerId, difference);
		if (result.isSuccess()) {
			historyRepository.record("ADMIN_SET", actorId, playerId, targetBalance, result.getBalance());
			if (comparison > 0) notifyReceived(playerId, difference, resolveSenderName(actorId));
		}
		return result;
	}

	private boolean validAdminAmount(double amount) {
		return Double.isFinite(amount) && amount > 0
				&& java.math.BigDecimal.valueOf(amount).scale() <= allowedFractionalDigits();
	}

	private int allowedFractionalDigits() {
		int digits = getFractionalDigits();
		// Vault uses -1 to indicate that the provider has no fixed decimal limit.
		return digits < 0 ? 8 : Math.min(8, digits);
	}

	@Override
	public double getBalance(UUID id) {
		EconomyService p = current();
		return p == null ? 0.0D : p.getBalance(id);
	}

	@Override
	public String format(double amount) {
		EconomyService p = current();
		return p == null ? String.format(java.util.Locale.US, "%.2f", amount) : p.format(amount);
	}

	@Override
	public int getFractionalDigits() {
		EconomyService p = current();
		return p == null ? 2 : p.getFractionalDigits();
	}

	@Override
	public EconomyResult deposit(UUID id, double amount) {
		return deposit(id, amount, "Server");
	}

	/** Deposits funds and identifies the origin in the recipient notification. */
	public EconomyResult deposit(UUID id, double amount, String senderName) {
		return depositInternal(id, amount, senderName, true);
	}

	/** Deposits a system reward without sending the generic economy notification. */
	public EconomyResult depositSilently(UUID id, double amount) {
		return depositInternal(id, amount, null, false);
	}

	private EconomyResult depositInternal(UUID id, double amount, String senderName, boolean notify) {
		EconomyService p = current();
		EconomyResult result = p == null
				? EconomyResult.of(EconomyResult.Status.UNAVAILABLE, amount, 0, "Economy unavailable")
				: p.deposit(id, amount);
		if (result.isSuccess()) {
			historyRepository.record("DEPOSIT", id, null, amount, result.getBalance());
			if (notify) notifyReceived(id, amount, senderName);
		}
		return result;
	}

	@Override
	public EconomyResult withdraw(UUID id, double amount) {
		EconomyService p = current();
		EconomyResult result = p == null
				? EconomyResult.of(EconomyResult.Status.UNAVAILABLE, amount, 0, "Economy unavailable")
				: p.withdraw(id, amount);
		if (result.isSuccess())
			historyRepository.record("WITHDRAW", id, null, amount, result.getBalance());
		return result;
	}

	/** Sends one centralized notification after a successful incoming payment. */
	private void notifyReceived(UUID playerId, double amount, String senderName) {
		if (messages == null || playerId == null || !Double.isFinite(amount) || amount <= 0.0D) return;
		Runnable notify = () -> {
			Player player = Bukkit.getPlayer(playerId);
			if (player == null || !player.isOnline()) return;
			java.util.Map<String, String> values = new java.util.HashMap<>();
			values.put("amount", format(amount));
			values.put("balance", format(getBalance(playerId)));
			values.put("sender", senderName == null || senderName.trim().isEmpty() ? "Server" : senderName);
			player.sendMessage(messages.get("economy.received", values));
		};
		if (Bukkit.isPrimaryThread()) notify.run();
		else Bukkit.getScheduler().runTask(plugin, notify);
	}

	private String resolveSenderName(UUID actorId) {
		if (actorId == null) return "Console";
		Player online = Bukkit.getPlayer(actorId);
		if (online != null) return online.getName();
		String known = historyRepository.getKnownAccountName(actorId);
		return known == null || known.trim().isEmpty() ? "Console" : known;
	}

}
