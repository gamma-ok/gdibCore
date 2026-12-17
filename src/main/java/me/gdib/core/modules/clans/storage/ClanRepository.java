package me.gdib.core.modules.clans.storage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.common.storage.StorageManager;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.model.ClanMember;
import me.gdib.core.modules.clans.model.ClanInvitation;

/** Persists one complete clan aggregate per storage key. */
public final class ClanRepository {
    private static final String PREFIX = "clans:clan:";
    private final StorageManager storage;
    private final Logger logger;

    public ClanRepository(StorageManager storage, Logger logger) {
        this.storage = java.util.Objects.requireNonNull(storage, "Storage manager cannot be null");
        this.logger = java.util.Objects.requireNonNull(logger, "Logger cannot be null");
    }

    public CompletableFuture<Map<UUID, Clan>> loadAll() {
        return storage.loadAll(PREFIX).thenApply(rows -> {
            Map<UUID, Clan> loaded = new LinkedHashMap<>();
            for (Map.Entry<String, String> row : rows.entrySet()) {
                try {
                    String rawId = row.getKey().substring(PREFIX.length());
                    UUID id = UUID.fromString(rawId);
                    Clan clan = deserialize(id, row.getValue());
                    if (!id.equals(clan.getUniqueId()))
                        throw new IllegalArgumentException("Stored clan UUID does not match its storage key");
                    clan.validateAggregate();
                    loaded.put(id, clan);
                } catch (Exception exception) {
                    logger.warning("[Clans] Skipping malformed clan record '" + row.getKey() + "': "
                            + exception.getMessage());
                }
            }
            return loaded;
        });
    }

    public CompletableFuture<Void> save(Clan clan) {
        java.util.Objects.requireNonNull(clan, "Clan cannot be null");
        clan.validateAggregate();
        String serialized = serialize(clan);
        return storage.save(key(clan.getUniqueId()), serialized);
    }

    public CompletableFuture<Void> delete(UUID clanId) {
        return storage.delete(key(java.util.Objects.requireNonNull(clanId, "Clan UUID cannot be null")));
    }

    private String key(UUID id) { return PREFIX + id.toString(); }

    private String serialize(Clan clan) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", 1);
        yaml.set("name", clan.getName());
        yaml.set("tag", clan.getTag());
        yaml.set("leader", clan.getLeaderId().toString());
        yaml.set("created-at", clan.getCreatedAt());
        yaml.set("points", clan.getPoints());
        yaml.set("progression.total-xp", clan.getTotalXp());
        yaml.set("progression.level-xp", clan.getLevelXp());
        yaml.set("progression.level", clan.getLevel());
        yaml.set("statistics.kills", clan.getKills());
        yaml.set("statistics.deaths", clan.getDeaths());
        yaml.set("statistics.koth-captures", clan.getKothCaptures());
        yaml.set("settings.pvp-enabled", clan.isPvpEnabled());
        for (ClanMember member : clan.getMembers().values()) {
            String path = "members." + member.getUniqueId().toString();
            yaml.set(path + ".name", member.getName());
            yaml.set(path + ".rank", member.getRankId());
            yaml.set(path + ".joined-at", member.getJoinedAt());
            yaml.set(path + ".contributed-points", member.getContributedPoints());
            yaml.set(path + ".kills", member.getKills());
            yaml.set(path + ".best-killstreak", member.getBestKillstreak());
        }
        java.util.List<String> allies = new java.util.ArrayList<>();
        for (UUID ally : clan.getAllies()) allies.add(ally.toString());
        yaml.set("allies", allies);
        java.util.List<String> allianceRequests = new java.util.ArrayList<>();
        for (UUID target : clan.getOutgoingAllianceRequests()) {
            allianceRequests.add(target.toString());
            yaml.set("alliance-requests.created-at." + target, clan.getOutgoingAllianceRequestCreatedAt(target));
        }
        yaml.set("alliance-requests.outgoing", allianceRequests);
        int invitationIndex = 0;
        for (ClanInvitation invitation : clan.getInvitations()) {
            String path = "invitations." + invitationIndex++;
            yaml.set(path + ".id", invitation.getId().toString());
            yaml.set(path + ".inviter", invitation.getInviterId().toString());
            yaml.set(path + ".inviter-name", invitation.getInviterName());
            yaml.set(path + ".invitee", invitation.getInviteeId().toString());
            yaml.set(path + ".invitee-name", invitation.getInviteeName());
            yaml.set(path + ".created-at", invitation.getCreatedAt());
            yaml.set(path + ".expires-at", invitation.getExpiresAt());
            yaml.set(path + ".status", invitation.getStatus().name());
        }
        return yaml.saveToString();
    }

    private Clan deserialize(UUID id, String serialized) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(serialized);
        int schemaVersion = yaml.getInt("schema-version", 1);
        if (schemaVersion != 1)
            throw new IllegalArgumentException("Unsupported clan record schema version: " + schemaVersion);
        UUID leaderId = UUID.fromString(required(yaml.getString("leader"), "leader"));
        Clan clan = new Clan(id, required(yaml.getString("name"), "name"), yaml.getString("tag"), leaderId,
                yaml.getLong("created-at"), yaml.getDouble("points"), yaml.getLong("progression.total-xp"),
                yaml.getLong("progression.level-xp"), yaml.getInt("progression.level", 1),
                yaml.getLong("statistics.kills"), yaml.getLong("statistics.deaths"),
                yaml.getLong("statistics.koth-captures"), yaml.getBoolean("settings.pvp-enabled", false));

        ConfigurationSection members = yaml.getConfigurationSection("members");
        if (members == null)
            throw new IllegalArgumentException("Missing members section");
        for (String rawMemberId : members.getKeys(false)) {
            UUID memberId = UUID.fromString(rawMemberId);
            String path = "members." + rawMemberId;
            ClanMember member = new ClanMember(memberId, required(yaml.getString(path + ".name"), path + ".name"),
                    required(yaml.getString(path + ".rank"), path + ".rank"), yaml.getLong(path + ".joined-at"),
                    yaml.getDouble(path + ".contributed-points"), yaml.getLong(path + ".kills"),
                    yaml.getLong(path + ".best-killstreak"));
            clan.addMember(member);
        }
        for (String rawAllyId : yaml.getStringList("allies")) clan.addAlly(UUID.fromString(rawAllyId));
        for (String rawTargetId : yaml.getStringList("alliance-requests.outgoing")) {
            UUID targetId = UUID.fromString(rawTargetId);
            clan.addOutgoingAllianceRequest(targetId,
                    yaml.getLong("alliance-requests.created-at." + rawTargetId, 0L));
        }
        ConfigurationSection invitations = yaml.getConfigurationSection("invitations");
        if (invitations != null) {
            for (String index : invitations.getKeys(false)) {
                String path = "invitations." + index;
                clan.addInvitation(new ClanInvitation(
                        UUID.fromString(required(yaml.getString(path + ".id"), path + ".id")), id,
                        UUID.fromString(required(yaml.getString(path + ".inviter"), path + ".inviter")),
                        required(yaml.getString(path + ".inviter-name"), path + ".inviter-name"),
                        UUID.fromString(required(yaml.getString(path + ".invitee"), path + ".invitee")),
                        required(yaml.getString(path + ".invitee-name"), path + ".invitee-name"),
                        yaml.getLong(path + ".created-at"), yaml.getLong(path + ".expires-at"),
                        ClanInvitation.Status.valueOf(required(yaml.getString(path + ".status"), path + ".status"))));
            }
        }
        return clan;
    }

    private String required(String value, String path) {
        if (value == null || value.trim().isEmpty())
            throw new IllegalArgumentException("Missing required clan field: " + path);
        return value;
    }
}
