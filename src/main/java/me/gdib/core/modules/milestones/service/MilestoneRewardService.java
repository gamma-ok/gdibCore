package me.gdib.core.modules.milestones.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import me.gdib.core.common.config.ConfigManager;
import me.gdib.core.common.inventory.CustomStackInventory;
import me.gdib.core.economy.EconomyResult;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.modules.milestones.model.MilestoneScope;
import me.gdib.core.modules.milestones.storage.MilestoneDeliveryJournal;
import me.gdib.core.modules.milestones.storage.MilestoneDeliveryJournal.Entry;

/** Journal-backed reward delivery. All Bukkit side effects run on the primary thread. */
public final class MilestoneRewardService {
    public enum Result { SUCCESS, DATA_NOT_READY, NOT_CLAIMABLE, INVENTORY_FULL, CONFIGURATION_ERROR, DELIVERY_FAILED, NEEDS_REVIEW }

    private interface DeliveryStep { void execute(Player player, String clanName, int milestoneId) throws Exception; }
    private static final class Step {
        final String id;
        final DeliveryStep action;
        Step(String id, DeliveryStep action) { this.id = id; this.action = action; }
    }

    private final MilestonesService milestones;
    private final ConfigManager configs;
    private final EconomyService economy;
    private final MilestoneDeliveryJournal journal;
    private final JavaPlugin plugin;
    private final Logger logger;
    private final boolean automatic;
    private final boolean requirePrevious;
    private final boolean dropOnFull;
    private final Set<String> activeClaims = ConcurrentHashMap.newKeySet();
    private final Set<String> reviewClaims = ConcurrentHashMap.newKeySet();

    public MilestoneRewardService(MilestonesService milestones, ConfigManager configs,
            EconomyService economy, FileConfiguration moduleConfig, MilestoneDeliveryJournal journal,
            JavaPlugin plugin, Logger logger) {
        this.milestones = milestones;
        this.configs = configs;
        this.economy = economy;
        this.journal = journal;
        this.plugin = plugin;
        this.logger = logger;
        this.automatic = moduleConfig.getBoolean("rewards.automatic", false);
        this.requirePrevious = !automatic && moduleConfig.getBoolean("rewards.claim.require-previous", true);
        this.dropOnFull = moduleConfig.getBoolean("rewards.items.drop-on-full", true);
    }

    public boolean isAutomatic() { return automatic; }

    /**
     * Starts a manual claim. Must be called on the server thread. A durable journal entry is
     * written before any reward side effect. An interrupted STARTED step is never replayed.
     */
    public CompletableFuture<Result> claimAsync(Player player, MilestoneScope scope, UUID ownerId,
            String category, int milestoneId, String clanName) {
        return claimInternal(player, scope, ownerId, category, milestoneId, clanName, false);
    }

    /** Automatic delivery bypasses manual sequential claiming but keeps eligibility and journal checks. */
    public CompletableFuture<Result> claimAutomaticallyAsync(Player player, MilestoneScope scope, UUID ownerId,
            String category, int milestoneId, String clanName) {
        return claimInternal(player, scope, ownerId, category, milestoneId, clanName, true);
    }

    private CompletableFuture<Result> claimInternal(Player player, MilestoneScope scope, UUID ownerId,
            String category, int milestoneId, String clanName, boolean automaticDelivery) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Milestone claims must start on the server thread");
        if (player == null || !milestones.isReady()) return completed(Result.DATA_NOT_READY);
        if (automatic != automaticDelivery) return completed(Result.NOT_CLAIMABLE);
        UUID claimant = player.getUniqueId();
        String claimIdentity = scope + "|" + ownerId + "|" + category + "|" + milestoneId + "|" + claimant;
        if (reviewClaims.contains(claimIdentity)) return completed(Result.NEEDS_REVIEW);
        if (!activeClaims.add(claimIdentity)) return completed(Result.NOT_CLAIMABLE);
        MilestonesService.ClaimStatus status = milestones.checkClaim(scope, ownerId, category,
                milestoneId, claimant, automaticDelivery ? false : requirePrevious);
        if (status != MilestonesService.ClaimStatus.CLAIMABLE) { activeClaims.remove(claimIdentity); return completed(Result.NOT_CLAIMABLE); }

        final List<Step> steps;
        try {
            ConfigurationSection rewards = categoryConfig(scope, category)
                    .getConfigurationSection("milestones." + milestoneId + ".rewards");
            if (rewards == null) { activeClaims.remove(claimIdentity); return completed(Result.CONFIGURATION_ERROR); }
            if (!dropOnFull && !canFitItems(player, rewards)) {
                activeClaims.remove(claimIdentity);
                return completed(Result.INVENTORY_FULL);
            }
            steps = buildSteps(rewards, player.getName(), claimant);
        } catch (RuntimeException exception) {
            logger.warning("[Milestones] Invalid reward configuration for " + category + "/" + milestoneId
                    + ": " + exception.getMessage());
            activeClaims.remove(claimIdentity);
            return completed(Result.CONFIGURATION_ERROR);
        }

        List<String> stepIds = new ArrayList<>();
        for (Step step : steps) stepIds.add(step.id);
        CompletableFuture<Result> result = new CompletableFuture<>();
        result.whenComplete((value, error) -> activeClaims.remove(claimIdentity));
        journal.begin(scope, ownerId, category, milestoneId, claimant, stepIds).whenComplete((entry, beginError) -> {
            if (beginError != null) { result.complete(Result.DELIVERY_FAILED); return; }
            if (!entry.isNewlyCreated()) {
                if (entry.getState() == MilestoneDeliveryJournal.State.COMPLETED) {
                    onMainThread(() -> milestones.completeClaim(scope, ownerId, category, milestoneId, claimant))
                            .thenCompose(future -> future)
                            .whenComplete((ignored, recoveryError) -> result.complete(recoveryError == null
                                    ? Result.SUCCESS : Result.NEEDS_REVIEW));
                    return;
                }
                // A STARTED step has an uncertain external outcome. Never replay it automatically.
                boolean uncertain = false;
                for (String stepId : entry.getSteps()) {
                    if (entry.getStepState(stepId) == MilestoneDeliveryJournal.StepState.STARTED) {
                        uncertain = true;
                        break;
                    }
                }
                List<String> recordedIds = entry.getSteps();
                if (uncertain || !recordedIds.equals(stepIds)) {
                    String detail = uncertain
                            ? "A delivery step was STARTED before interruption; its external outcome is uncertain."
                            : "The configured reward steps no longer match the persisted delivery journal.";
                    journal.requireReview(entry, detail).whenComplete((review, reviewError) -> {
                        reviewClaims.add(claimIdentity);
                        result.complete(Result.NEEDS_REVIEW);
                    });
                    return;
                }
                // PREPARED/IN_PROGRESS records containing only PENDING and COMPLETED steps
                // are safe to resume. processStep skips completed steps and executes only PENDING ones.
            }
            processStep(0, entry, steps, claimant, player.getName(), clanName, milestoneId)
                    .thenCompose(finished -> journal.complete(finished))
                    .thenCompose(ignored -> onMainThread(() -> {
                        Player online = Bukkit.getPlayer(claimant);
                        if (online == null) throw new IllegalStateException("Claimant disconnected before claim finalization");
                        return milestones.completeClaim(scope, ownerId, category, milestoneId, claimant);
                    }).thenCompose(future -> future))
                    .whenComplete((ignored, error) -> {
                        if (error == null) result.complete(Result.SUCCESS);
                        else {
                            logger.severe("[Milestones] Delivery for " + claimant + " milestone " + milestoneId
                                    + " requires reconciliation: " + rootMessage(error));
                            reviewClaims.add(claimIdentity);
                            result.complete(Result.NEEDS_REVIEW);
                        }
                    });
        });
        return result;
    }

    private CompletableFuture<Entry> processStep(int index, Entry entry, List<Step> steps, UUID claimant,
            String playerName, String clanName, int milestoneId) {
        if (index >= steps.size()) return CompletableFuture.completedFuture(entry);
        Step step = steps.get(index);
        if (entry.getStepState(step.id) == MilestoneDeliveryJournal.StepState.COMPLETED)
            return processStep(index + 1, entry, steps, claimant, playerName, clanName, milestoneId);
        if (entry.getStepState(step.id) == MilestoneDeliveryJournal.StepState.STARTED)
            return journal.requireReview(entry, "Delivery step outcome is uncertain: " + step.id)
                    .thenCompose(review -> MilestoneRewardService.<Entry>failed(
                            new DeliveryFailure("Delivery step requires manual review: " + step.id)));
        return journal.markStepStarted(entry, step.id).thenCompose(started ->
                onMainThread(() -> {
                    Player player = Bukkit.getPlayer(claimant);
                    if (player == null && step.id.startsWith("item:"))
                        throw new IllegalStateException("Player disconnected before item delivery");
                    step.action.execute(player, clanName, milestoneId);
                    return started;
                }).<CompletableFuture<Entry>>handle((ignored, actionError) -> {
                    if (actionError == null) {
                        return journal.markStepCompleted(started, step.id);
                    }
                    String errorMessage = rootMessage(actionError);
                    return journal.requireReview(started, errorMessage)
                            .thenCompose(review -> MilestoneRewardService.<Entry>failed(
                                    new DeliveryFailure(errorMessage)));
                }).thenCompose(future -> future)
        ).thenCompose(completed -> processStep(index + 1, completed, steps, claimant,
                playerName, clanName, milestoneId));
    }

    private List<Step> buildSteps(ConfigurationSection rewards, String playerName, UUID claimantId) {
        List<Step> result = new ArrayList<>();
        double money = rewards.getDouble("money", 0.0D);
        if (money > 0.0D) result.add(new Step("money", (player, clan, id) -> {
            if (economy == null || !economy.isAvailable()) throw new IllegalStateException("Economy is unavailable");
            EconomyResult deposit = economy.deposit(claimantId, money);
            if (deposit == null || !deposit.isSuccess()) throw new IllegalStateException("Economy deposit rejected: "
                    + (deposit == null ? "no result" : deposit.getStatus()));
        }));
        int itemIndex = 0;
        for (Map<?, ?> raw : rewards.getMapList("items")) {
            final int index = itemIndex++;
            // Validate and materialize every item before the delivery journal is created.
            final ItemStack configuredItem = createItem(raw, playerName);
            if (configuredItem == null) throw new IllegalArgumentException("Invalid item definition at index " + index);
            result.add(new Step("item:" + index, (player, clan, id) -> {
                if (player == null) throw new IllegalStateException("Player is offline");
                ItemStack item = configuredItem.clone();
                List<ItemStack> leftovers = CustomStackInventory.add(player.getInventory(), item);
                if (!leftovers.isEmpty()) {
                    if (!dropOnFull) throw new IllegalStateException("Player inventory became full during reward delivery");
                    for (ItemStack leftover : leftovers) player.getWorld().dropItemNaturally(player.getLocation(), leftover);
                }
            }));
        }
        int commandIndex = 0;
        for (String configured : rewards.getStringList("commands")) {
            final String commandTemplate = configured;
            final int index = commandIndex++;
            result.add(new Step("command:" + index, (player, clan, id) -> {
                String command = replace(commandTemplate, playerName, clan, id);
                if (command.startsWith("/")) command = command.substring(1);
                if (command.trim().isEmpty() || !Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command))
                    throw new IllegalStateException("Command returned false: " + command);
            }));
        }
        return result;
    }

    private boolean canFitItems(Player player, ConfigurationSection rewards) {
        org.bukkit.inventory.Inventory simulated = Bukkit.createInventory(null, 36);
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < Math.min(contents.length, 36); i++) {
            ItemStack item = contents[i];
            if (item != null) simulated.setItem(i, item.clone());
        }
        for (Map<?, ?> raw : rewards.getMapList("items")) {
            ItemStack item = createItem(raw, player.getName());
            if (item == null) return false;
            if (!CustomStackInventory.add(simulated, item).isEmpty()) return false;
        }
        return true;
    }

    private FileConfiguration categoryConfig(MilestoneScope scope, String category) {
        String side = scope == MilestoneScope.PLAYER ? "player" : "clan";
        FileConfiguration config = configs.getConfig("modules/milestones/" + side + "/" + category + ".yml");
        if (config == null) throw new IllegalStateException("Missing category configuration: " + side + "/" + category);
        return config;
    }

    private ItemStack createItem(Map<?, ?> raw, String playerName) {
        Object materialValue = raw.get("material");
        Material material = null;
        if (materialValue instanceof Number) material = Material.getMaterial(((Number) materialValue).intValue());
        else if (materialValue != null) material = Material.getMaterial(String.valueOf(materialValue).toUpperCase(java.util.Locale.ROOT));
        if (material == null || material == Material.AIR) return null;
        int amount = number(raw.get("amount"), 1);
        if (amount < 1 || amount > CustomStackInventory.MAX_ITEM_AMOUNT) return null;
        ItemStack item = new ItemStack(material, amount, (short) number(raw.get("data"), 0));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            Object name = raw.get("name");
            if (name != null) meta.setDisplayName(color(replaceText(String.valueOf(name), playerName)));
            Object lore = raw.get("lore");
            if (lore instanceof List<?>) {
                List<String> lines = new ArrayList<>();
                for (Object line : (List<?>) lore) lines.add(color(replaceText(String.valueOf(line), playerName)));
                meta.setLore(lines);
            }
            item.setItemMeta(meta);
        }
        Object enchants = raw.get("enchantments");
        if (enchants instanceof Map<?, ?>) for (Map.Entry<?, ?> enchant : ((Map<?, ?>) enchants).entrySet()) {
            Enchantment type = resolveEnchantment(String.valueOf(enchant.getKey()));
            if (type == null) throw new IllegalArgumentException("Unknown enchantment: " + enchant.getKey());
            item.addUnsafeEnchantment(type, number(enchant.getValue(), 1));
        }
        return item;
    }


    /** Resolves modern/common enchantment names to the Bukkit 1.8.8 constants. */
    private Enchantment resolveEnchantment(String input) {
        String key = input.toUpperCase(java.util.Locale.ROOT).replace('-', '_').replace(' ', '_');
        switch (key) {
            case "RESPIRATION": key = "OXYGEN"; break;
            case "AQUA_AFFINITY": key = "WATER_WORKER"; break;
            case "SHARPNESS": key = "DAMAGE_ALL"; break;
            case "SMITE": key = "DAMAGE_UNDEAD"; break;
            case "BANE_OF_ARTHROPODS": key = "DAMAGE_ARTHROPODS"; break;
            case "UNBREAKING": key = "DURABILITY"; break;
            case "EFFICIENCY": key = "DIG_SPEED"; break;
            case "POWER": key = "ARROW_DAMAGE"; break;
            case "PUNCH": key = "ARROW_KNOCKBACK"; break;
            case "FLAME": key = "ARROW_FIRE"; break;
            case "INFINITY": key = "ARROW_INFINITE"; break;
            case "PROTECTION": key = "PROTECTION_ENVIRONMENTAL"; break;
            case "FIRE_PROTECTION": key = "PROTECTION_FIRE"; break;
            case "FEATHER_FALLING": key = "PROTECTION_FALL"; break;
            case "BLAST_PROTECTION": key = "PROTECTION_EXPLOSIONS"; break;
            case "PROJECTILE_PROTECTION": key = "PROTECTION_PROJECTILE"; break;
            case "FORTUNE": key = "LOOT_BONUS_BLOCKS"; break;
            case "LOOTING": key = "LOOT_BONUS_MOBS"; break;
            case "LUCK_OF_THE_SEA": key = "LUCK"; break;
            default: break;
        }
        try { return Enchantment.getByName(key); }
        catch (Exception ignored) { return null; }
    }

    private String replace(String input, String playerName, String clanName, int milestoneId) {
        return input.replace("<player>", playerName).replace("<clan>", clanName == null ? "" : clanName)
                .replace("<milestone>", String.valueOf(milestoneId));
    }
    private String replaceText(String input, String playerName) { return input.replace("%player_name%", playerName).replace("<player>", playerName); }
    private String color(String input) { return input.replace('&', '\u00a7'); }
    private int number(Object value, int fallback) { return value instanceof Number ? ((Number) value).intValue() : fallback; }

    private <T> CompletableFuture<T> onMainThread(java.util.concurrent.Callable<T> action) {
        CompletableFuture<T> future = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            try { future.complete(action.call()); }
            catch (Throwable error) { future.completeExceptionally(error); }
        });
        return future;
    }
    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current.getCause() != null) && current.getCause() != null)
            current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
    private static <T> CompletableFuture<T> completed(T value) { return CompletableFuture.completedFuture(value); }
    private static <T> CompletableFuture<T> failed(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<>(); future.completeExceptionally(error); return future;
    }
    private static final class DeliveryFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;
        DeliveryFailure(String message) { super(message); }
    }
}
