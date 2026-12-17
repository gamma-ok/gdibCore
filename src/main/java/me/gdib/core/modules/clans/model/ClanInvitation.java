package me.gdib.core.modules.clans.model;

import java.util.Objects;
import java.util.UUID;

/** Persistent invitation record used to track a pending clan invitation. */
public final class ClanInvitation {
    public enum Status { PENDING, ACCEPTED, EXPIRED, CANCELLED }
    private final UUID id;
    private final UUID clanId;
    private final UUID inviterId;
    private final String inviterName;
    private final UUID inviteeId;
    private final String inviteeName;
    private final long createdAt;
    private final long expiresAt;
    private Status status;

    public ClanInvitation(UUID id, UUID clanId, UUID inviterId, String inviterName, UUID inviteeId,
            String inviteeName, long createdAt, long expiresAt, Status status) {
        this.id = Objects.requireNonNull(id, "Invitation id cannot be null");
        this.clanId = Objects.requireNonNull(clanId, "Clan id cannot be null");
        this.inviterId = Objects.requireNonNull(inviterId, "Inviter id cannot be null");
        this.inviteeId = Objects.requireNonNull(inviteeId, "Invitee id cannot be null");
        if (inviterName == null || inviterName.trim().isEmpty() || inviteeName == null || inviteeName.trim().isEmpty())
            throw new IllegalArgumentException("Invitation player names cannot be empty");
        if (createdAt < 0L || expiresAt < createdAt) throw new IllegalArgumentException("Invalid invitation timestamps");
        this.inviterName = inviterName;
        this.inviteeName = inviteeName;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.status = Objects.requireNonNull(status, "Invitation status cannot be null");
    }
    public UUID getId() { return id; }
    public UUID getClanId() { return clanId; }
    public UUID getInviterId() { return inviterId; }
    public String getInviterName() { return inviterName; }
    public UUID getInviteeId() { return inviteeId; }
    public String getInviteeName() { return inviteeName; }
    public long getCreatedAt() { return createdAt; }
    public long getExpiresAt() { return expiresAt; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = Objects.requireNonNull(status, "Status cannot be null"); }
}
