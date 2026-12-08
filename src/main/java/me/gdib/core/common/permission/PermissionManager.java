package me.gdib.core.common.permission;

import java.util.Objects;

import org.bukkit.command.CommandSender;

import me.gdib.core.common.message.MessageManager;

public final class PermissionManager {

	private final MessageManager messages;

	public PermissionManager(MessageManager messages) {
		this.messages = Objects.requireNonNull(messages, "MessageManager cannot be null");
	}

	// =========================================================
	// PERMISSION CHECKS
	// =========================================================

	public boolean hasPermission(CommandSender sender, String permission) {
		if (sender == null || permission == null || permission.trim().isEmpty()) {
			return false;
		}

		return sender.hasPermission(permission);
	}

	public boolean hasAllPermissions(CommandSender sender, String... permissions) {
		if (sender == null || permissions == null) {
			return false;
		}

		for (String permission : permissions) {
			if (!hasPermission(sender, permission)) {
				return false;
			}
		}

		return true;
	}

	public boolean hasAnyPermission(CommandSender sender, String... permissions) {
		if (sender == null || permissions == null) {
			return false;
		}

		for (String permission : permissions) {
			if (hasPermission(sender, permission)) {
				return true;
			}
		}

		return false;
	}

	// =========================================================
	// PERMISSION MESSAGES
	// =========================================================

	public String getPermissionMessage() {
		return messages.get("general.no-permission");
	}

	public void sendPermissionMessage(CommandSender sender) {
		if (sender == null) {
			return;
		}

		String message = getPermissionMessage();

		sender.sendMessage(message);
	}
}
