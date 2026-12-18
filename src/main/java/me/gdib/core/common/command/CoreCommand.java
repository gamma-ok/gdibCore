package me.gdib.core.common.command;

public interface CoreCommand {

	String getName();

	String getDescription();

	String getUsage();

	default String getUsage(CommandContext context) {
		return getUsage();
	}

	CommandResult execute(CommandContext context);

	default java.util.List<String> tabComplete(CommandContext context) {
		return java.util.Collections.emptyList();
	}
}