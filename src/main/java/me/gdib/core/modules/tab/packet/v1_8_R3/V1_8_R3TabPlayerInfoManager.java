package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import net.minecraft.server.v1_8_R3.PacketPlayOutPlayerInfo;

public final class V1_8_R3TabPlayerInfoManager {

    /*
     * Viewer UUID -> Target UUID -> Display name
     *
     * A null display name means the original profile name
     * is being displayed.
     */
    private final Map<UUID, Map<UUID, String>> registeredNames =
            new LinkedHashMap<>();

    private final V1_8_R3TabPlayerInfoPacketFactory packetFactory;

    private final V1_8_R3PacketSender packetSender;

    public V1_8_R3TabPlayerInfoManager(
            V1_8_R3TabPlayerInfoPacketFactory packetFactory,
            V1_8_R3PacketSender packetSender
    ) {
        this.packetFactory = Objects.requireNonNull(
                packetFactory,
                "PlayerInfoPacketFactory cannot be null"
        );

        this.packetSender = Objects.requireNonNull(
                packetSender,
                "PacketSender cannot be null"
        );
    }

    // =====================================================
    // DISPLAY NAME REGISTRATION
    // =====================================================

    /**
     * Registers or updates a target player's display name
     * for a specific viewer.
     *
     * A null display name restores the original profile name.
     */
    public void updateDisplayName(
            Player viewer,
            Player target,
            String displayName
    ) {
        ensureMainThread();

        Objects.requireNonNull(viewer, "Viewer cannot be null");
        Objects.requireNonNull(target, "Target cannot be null");

        if (!viewer.isOnline() || !target.isOnline()) {
            return;
        }

        UUID viewerId = viewer.getUniqueId();
        UUID targetId = target.getUniqueId();

        Map<UUID, String> viewerNames =
                registeredNames.computeIfAbsent(
                        viewerId,
                        key -> new LinkedHashMap<>()
                );

        // Avoid unnecessary packet transmission.
        if (viewerNames.containsKey(targetId)
                && Objects.equals(
                        viewerNames.get(targetId),
                        displayName
                )) {
            return;
        }

        PacketPlayOutPlayerInfo packet =
                packetFactory.createUpdateDisplayNamePacket(
                        target,
                        displayName
                );

        packetSender.send(viewer, packet);

        viewerNames.put(targetId, displayName);
    }

    /**
     * Restores the original profile name for a target player.
     */
    public void restoreDisplayName(
            Player viewer,
            Player target
    ) {
        ensureMainThread();

        Objects.requireNonNull(viewer, "Viewer cannot be null");
        Objects.requireNonNull(target, "Target cannot be null");

        UUID viewerId = viewer.getUniqueId();
        UUID targetId = target.getUniqueId();

        Map<UUID, String> viewerNames =
                registeredNames.get(viewerId);

        if (viewerNames == null
                || !viewerNames.containsKey(targetId)) {
            return;
        }

        if (viewer.isOnline() && target.isOnline()) {
            PacketPlayOutPlayerInfo packet =
                    packetFactory.createUpdateDisplayNamePacket(
                            target,
                            null
                    );

            packetSender.send(viewer, packet);
        }

        viewerNames.remove(targetId);

        if (viewerNames.isEmpty()) {
            registeredNames.remove(viewerId);
        }
    }

    // =====================================================
    // CLEANUP
    // =====================================================

    /**
     * Restores all registered display names for a viewer.
     */
    public void clear(Player viewer) {
        ensureMainThread();

        Objects.requireNonNull(viewer, "Viewer cannot be null");

        UUID viewerId = viewer.getUniqueId();

        Map<UUID, String> viewerNames =
                registeredNames.remove(viewerId);

        if (viewerNames == null || !viewer.isOnline()) {
            return;
        }

        for (UUID targetId : viewerNames.keySet()) {

            Player target = Bukkit.getPlayer(targetId);

            if (target == null || !target.isOnline()) {
                continue;
            }

            PacketPlayOutPlayerInfo packet =
                    packetFactory.createUpdateDisplayNamePacket(
                            target,
                            null
                    );

            packetSender.send(viewer, packet);
        }
    }

    /**
     * Forgets all display-name state belonging to a disconnected viewer.
     */
    public void forget(UUID viewerId) {
        ensureMainThread();

        Objects.requireNonNull(
                viewerId,
                "Viewer UUID cannot be null"
        );

        registeredNames.remove(viewerId);
    }

    /**
     * Removes a disconnected target from every viewer's state.
     *
     * No packet is sent because the target is no longer online.
     */
    public void forgetTarget(UUID targetId) {
        ensureMainThread();

        Objects.requireNonNull(
                targetId,
                "Target UUID cannot be null"
        );

        registeredNames.values().forEach(
                viewerNames -> viewerNames.remove(targetId)
        );

        registeredNames.entrySet().removeIf(
                entry -> entry.getValue().isEmpty()
        );
    }

    // =====================================================
    // STATE QUERIES
    // =====================================================

    public boolean isRegistered(
            UUID viewerId,
            UUID targetId
    ) {
        ensureMainThread();

        validateUUIDs(viewerId, targetId);

        Map<UUID, String> viewerNames =
                registeredNames.get(viewerId);

        return viewerNames != null
                && viewerNames.containsKey(targetId);
    }

    public String getDisplayName(
            UUID viewerId,
            UUID targetId
    ) {
        ensureMainThread();

        validateUUIDs(viewerId, targetId);

        Map<UUID, String> viewerNames =
                registeredNames.get(viewerId);

        if (viewerNames == null
                || !viewerNames.containsKey(targetId)) {
            return null;
        }

        return viewerNames.get(targetId);
    }

    /**
     * Returns a read-only snapshot of registered display names.
     */
    public Map<UUID, String> getRegisteredNames(UUID viewerId) {
        ensureMainThread();

        Objects.requireNonNull(
                viewerId,
                "Viewer UUID cannot be null"
        );

        Map<UUID, String> viewerNames =
                registeredNames.get(viewerId);

        if (viewerNames == null) {
            return Collections.emptyMap();
        }

        return Collections.unmodifiableMap(
                new LinkedHashMap<>(viewerNames)
        );
    }

    public int getRegisteredCount(UUID viewerId) {
        ensureMainThread();

        Objects.requireNonNull(
                viewerId,
                "Viewer UUID cannot be null"
        );

        Map<UUID, String> viewerNames =
                registeredNames.get(viewerId);

        return viewerNames == null
                ? 0
                : viewerNames.size();
    }

    // =====================================================
    // VALIDATION
    // =====================================================

    private void validateUUIDs(
            UUID viewerId,
            UUID targetId
    ) {
        Objects.requireNonNull(
                viewerId,
                "Viewer UUID cannot be null"
        );

        Objects.requireNonNull(
                targetId,
                "Target UUID cannot be null"
        );
    }

    private void ensureMainThread() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException(
                    "PlayerInfo management must run "
                    + "on the main server thread."
            );
        }
    }
}
