package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;

import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.craftbukkit.v1_8_R3.util.CraftChatMessage;
import org.bukkit.entity.Player;

import net.minecraft.server.v1_8_R3.EntityPlayer;
import net.minecraft.server.v1_8_R3.PacketPlayOutPlayerInfo;

public final class V1_8_R3TabPlayerInfoPacketFactory {

	private final Field actionField;
	private final Field entriesField;

	public V1_8_R3TabPlayerInfoPacketFactory() {
		try {
			Field resolvedActionField = null;
			Field resolvedEntriesField = null;

			for (Field field : PacketPlayOutPlayerInfo.class.getDeclaredFields()) {

				if (field.getType().isEnum()) {
					Object[] constants = field.getType().getEnumConstants();

					if (constants != null) {
						for (Object constant : constants) {
							if ("UPDATE_DISPLAY_NAME".equals(((Enum<?>) constant).name())) {
								resolvedActionField = field;
								break;
							}
						}
					}
				}

				if (List.class.isAssignableFrom(field.getType())) {
					resolvedEntriesField = field;
				}
			}

			if (resolvedActionField == null || resolvedEntriesField == null) {
				throw new IllegalStateException("Could not resolve PlayerInfo packet fields.");
			}

			resolvedActionField.setAccessible(true);
			resolvedEntriesField.setAccessible(true);

			this.actionField = resolvedActionField;
			this.entriesField = resolvedEntriesField;

		} catch (SecurityException exception) {
			throw new IllegalStateException("Could not initialize PlayerInfo packet factory.", exception);
		}
	}

	/**
	 * Creates an UPDATE_DISPLAY_NAME packet for one target player.
	 *
	 * A null displayName restores the original profile name.
	 *
	 * @param target      target player
	 * @param displayName custom display name, or null to restore
	 * @return constructed PlayerInfo packet
	 */
	public PacketPlayOutPlayerInfo createUpdateDisplayNamePacket(Player target, String displayName) {
		Objects.requireNonNull(target, "Target player cannot be null");

		if (!target.isOnline()) {
			throw new IllegalArgumentException("Target player must be online.");
		}

		try {
			PacketPlayOutPlayerInfo packet = new PacketPlayOutPlayerInfo();

			EntityPlayer entityPlayer = ((CraftPlayer) target).getHandle();

			// Build the display component.
			net.minecraft.server.v1_8_R3.IChatBaseComponent displayComponent = displayName == null ? null
					: CraftChatMessage.fromString(displayName)[0];

			// Create the PlayerInfoData entry.
			PacketPlayOutPlayerInfo.PlayerInfoData playerInfoData = packet.new PlayerInfoData(entityPlayer.getProfile(),
					entityPlayer.ping, entityPlayer.playerInteractManager.getGameMode(), displayComponent);

			// Set UPDATE_DISPLAY_NAME action.
			Object updateAction = findUpdateDisplayNameAction();

			actionField.set(packet, updateAction);

			// Add the entry to the packet's internal list.
			@SuppressWarnings("unchecked")
			List<PacketPlayOutPlayerInfo.PlayerInfoData> entries = (List<PacketPlayOutPlayerInfo.PlayerInfoData>) entriesField
					.get(packet);

			entries.add(playerInfoData);

			return packet;

		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException("Could not construct PlayerInfo update packet.", exception);
		}
	}

	/**
	 * Resolves the UPDATE_DISPLAY_NAME enum constant.
	 */
	private Object findUpdateDisplayNameAction() {

		for (Object constant : actionField.getType().getEnumConstants()) {

			if ("UPDATE_DISPLAY_NAME".equals(((Enum<?>) constant).name())) {
				return constant;
			}
		}

		throw new IllegalStateException("UPDATE_DISPLAY_NAME action is not available.");
	}
}
