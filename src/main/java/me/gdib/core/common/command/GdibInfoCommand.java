package me.gdib.core.common.command;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/** Displays gdibCore identity and live server metadata. */
public final class GdibInfoCommand implements CoreCommand {
    private static final Pattern RELEASE_PATTERN = Pattern.compile("\\bRelease\\s+(.+?)(?:\\s*\\(MC:|$)", Pattern.CASE_INSENSITIVE);
    private static final String SEPARATOR = "&8&m-----------------------------";

    private final JavaPlugin plugin;

    public GdibInfoCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getName() { return "gdib"; }

    @Override
    public String getDescription() { return "Display gdibCore and server information."; }

    @Override
    public String getUsage() { return "§cUsage: /gdib"; }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.hasArguments()) return CommandResult.USAGE_ERROR;

        String bukkitVersion = Bukkit.getVersion();
        String apiVersion = Bukkit.getBukkitVersion();
        String minecraftVersion = apiVersion == null ? "Unknown" : apiVersion.split("-", 2)[0];
        String release = extractRelease(bukkitVersion);
        String author = plugin.getDescription().getAuthors().isEmpty()
                ? "Unknown" : plugin.getDescription().getAuthors().get(0);

        send(sender, SEPARATOR);
        send(sender, "&b&l" + plugin.getDescription().getName());
        send(sender, "&b&l┃ &7Version: &f" + release);
        send(sender, "&b&l┃ &7Minecraft: &f" + minecraftVersion);
        send(sender, "&b&l┃ &7API: &f" + (apiVersion == null ? "Unknown" : apiVersion));
        sender.sendMessage("");
        send(sender, "&7Developed by &b" + author);
        send(sender, SEPARATOR);
        return CommandResult.SUCCESS;
    }

    private static String extractRelease(String serverVersion) {
        if (serverVersion == null) return "Unknown";
        Matcher matcher = RELEASE_PATTERN.matcher(serverVersion);
        if (matcher.find()) return "Release " + matcher.group(1).trim();
        return "Unknown";
    }

    private static void send(CommandSender sender, String message) {
        sender.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
    }
}
