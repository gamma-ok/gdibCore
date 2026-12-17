package me.gdib.core.utilities.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.kernel.CoreContext;

/** Essentials-style player teleport requests, owned by UtilitiesManager. */
public final class TeleportRequestCommand implements CoreCommand, Listener {
    private enum Type { TO_TARGET, TARGET_HERE }
    private static final Map<UUID, LinkedHashMap<UUID, Request>> INCOMING = new ConcurrentHashMap<>();
    private static final Set<UUID> AUTO_ACCEPT = ConcurrentHashMap.newKeySet();
    private final CoreContext core;
    private final String name;

    public TeleportRequestCommand(CoreContext core, String name) {
        this.core = core;
        this.name = name;
    }
    @Override public String getName() { return name; }
    @Override public String getDescription() { return "Player teleport request command."; }
    @Override public String getUsage() {
        switch (name) {
            case "tpa": case "tpahere": return "/" + name + " <player>";
            case "tpaall": return "/tpaall <player>";
            case "tpaccept": return "/tpaccept [player|*]";
            case "tpall": return "/tpall [player]";
            case "tpauto": case "tpacancel": return "/" + name + " [player]";
            default: return "/" + name;
        }
    }
    @Override public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        String[] args = context.getArguments();
        if (args.length > (name.equals("tpaccept") || name.equals("tpall") || name.equals("tpauto") || name.equals("tpacancel") ? 1 : 1)) return CommandResult.USAGE_ERROR;
        switch (name) {
            case "tpa": return request(sender, args, Type.TO_TARGET);
            case "tpahere": return request(sender, args, Type.TARGET_HERE);
            case "tpaall": return requestAll(sender, args);
            case "tpaccept": return accept(sender, args);
            case "tpall": return teleportAll(sender, args);
            case "tpauto": return toggleAuto(sender, args);
            case "tpacancel": return cancel(sender, args);
            default: return CommandResult.ERROR;
        }
    }
    @Override public List<String> tabComplete(CommandContext context) {
        if (context.getArgumentCount() != 1) return Collections.emptyList();
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
        if (name.equals("tpaccept") || name.equals("tpacancel")) names.add("*");
        return names;
    }

    private CommandResult request(CommandSender sender, String[] args, Type type) {
        if (!permission(sender, name)) return CommandResult.NO_PERMISSION;
        Player requester = requirePlayer(sender); if (requester == null) return CommandResult.SUCCESS;
        if (args.length != 1) return CommandResult.USAGE_ERROR;
        Player target = find(sender, args[0]); if (target == null) return CommandResult.SUCCESS;
        if (requester.equals(target)) { msg(sender, "self"); return CommandResult.SUCCESS; }
        if (!canTeleport(requester) || !canTeleport(target)) return CommandResult.SUCCESS;
        if (AUTO_ACCEPT.contains(target.getUniqueId())) {
            perform(requester, target, type);
            msg(target, "auto-accepted", "player", requester.getName());
            msg(requester, "accepted", "player", target.getName());
            return CommandResult.SUCCESS;
        }
        put(target, requester, type);
        msg(requester, "sent", "player", target.getName());
        msg(target, "received", "player", requester.getName(), "type", type == Type.TO_TARGET ? "to you" : "to them");
        return CommandResult.SUCCESS;
    }
    private CommandResult requestAll(CommandSender sender, String[] args) {
        if (!permission(sender, "tpaall")) return CommandResult.NO_PERMISSION;
        Player target = requirePlayer(sender); if (target == null) return CommandResult.SUCCESS;
        if (args.length != 1) return CommandResult.USAGE_ERROR;
        Player destination = find(sender, args[0]); if (destination == null) return CommandResult.SUCCESS;
        if (target.equals(destination)) { msg(sender, "self"); return CommandResult.SUCCESS; }
        if (!canTeleport(target) || !canTeleport(destination)) return CommandResult.SUCCESS;
        int sent = 0;
        for (Player recipient : Bukkit.getOnlinePlayers()) {
            if (recipient.equals(destination) || !canTeleport(recipient)) continue;
            put(recipient, destination, Type.TARGET_HERE);
            msg(recipient, "received-mass", "player", destination.getName());
            sent++;
        }
        msg(sender, "mass-sent", "player", destination.getName(), "count", String.valueOf(sent));
        return CommandResult.SUCCESS;
    }
    private CommandResult accept(CommandSender sender, String[] args) {
        if (!permission(sender, "tpaccept")) return CommandResult.NO_PERMISSION;
        Player target = requirePlayer(sender); if (target == null) return CommandResult.SUCCESS;
        LinkedHashMap<UUID, Request> requests = INCOMING.get(target.getUniqueId());
        if (requests == null || requests.isEmpty()) { msg(sender, "no-request"); return CommandResult.SUCCESS; }
        List<Request> selected = new ArrayList<>();
        if (args.length == 0) {
            Request latest = null;
            for (Request r : requests.values()) if (!r.expired()) latest = r;
            if (latest != null) selected.add(latest);
        } else if (args[0].equals("*")) {
            for (Request r : requests.values()) if (!r.expired()) selected.add(r);
        } else {
            Player requester = find(sender, args[0]); if (requester == null) return CommandResult.SUCCESS;
            Request r = requests.get(requester.getUniqueId()); if (r != null && !r.expired()) selected.add(r);
        }
        if (selected.isEmpty()) { prune(target.getUniqueId()); msg(sender, "no-request"); return CommandResult.SUCCESS; }
        for (Request request : selected) {
            Player requester = Bukkit.getPlayer(request.requester);
            if (requester == null || !requester.isOnline() || request.expired()) {
                requests.remove(request.requester);
                continue;
            }
            Player moving = request.type == Type.TO_TARGET ? requester : target;
            Player destination = request.type == Type.TO_TARGET ? target : requester;
            if (!canTeleport(moving) || !canTeleport(destination)) continue;
            requests.remove(request.requester);
            UtilityCommand.recordBackLocation(moving);
            moving.teleport(destination.getLocation());
            msg(moving, "accepted", "player", destination.getName());
            msg(destination, "accepted-by", "player", moving.getName());
        }
        if (requests.isEmpty()) INCOMING.remove(target.getUniqueId());
        return CommandResult.SUCCESS;
    }
    private CommandResult teleportAll(CommandSender sender, String[] args) {
        if (!permission(sender, "tpall")) return CommandResult.NO_PERMISSION;
        Player destination;
        if (args.length == 0) { destination = requirePlayer(sender); if (destination == null) return CommandResult.SUCCESS; }
        else { destination = find(sender, args[0]); if (destination == null) return CommandResult.SUCCESS; }
        if (!canTeleport(destination)) return CommandResult.SUCCESS;
        int moved = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.equals(destination) || !canTeleport(player)) continue;
            UtilityCommand.recordBackLocation(player); player.teleport(destination.getLocation()); moved++;
        }
        msg(sender, "all-teleported", "player", destination.getName(), "count", String.valueOf(moved));
        return CommandResult.SUCCESS;
    }
    private CommandResult toggleAuto(CommandSender sender, String[] args) {
        if (args.length > 1) return CommandResult.USAGE_ERROR;
        Player target;
        if (args.length == 0) { if (!permission(sender, "tpauto")) return CommandResult.NO_PERMISSION; target = requirePlayer(sender); }
        else { if (!permission(sender, "tpauto.others")) return CommandResult.NO_PERMISSION; target = find(sender, args[0]); }
        if (target == null) return CommandResult.SUCCESS;
        boolean enabled;
        if (AUTO_ACCEPT.remove(target.getUniqueId())) enabled = false;
        else { AUTO_ACCEPT.add(target.getUniqueId()); enabled = true; }
        msg(sender, enabled ? "auto-enabled" : "auto-disabled", "player", target.getName());
        return CommandResult.SUCCESS;
    }
    private CommandResult cancel(CommandSender sender, String[] args) {
        if (!permission(sender, "tpacancel")) return CommandResult.NO_PERMISSION;
        Player requester = requirePlayer(sender); if (requester == null) return CommandResult.SUCCESS;
        int removed = 0;
        for (Map.Entry<UUID, LinkedHashMap<UUID, Request>> entry : new ArrayList<>(INCOMING.entrySet())) {
            Player target = Bukkit.getPlayer(entry.getKey());
            if (args.length == 1 && !args[0].equals("*") && (target == null || !target.getName().equalsIgnoreCase(args[0]))) continue;
            if (entry.getValue().remove(requester.getUniqueId()) != null) {
                removed++;
                if (target != null) msg(target, "cancelled-by", "player", requester.getName());
            }
            if (entry.getValue().isEmpty()) INCOMING.remove(entry.getKey());
        }
        msg(sender, removed == 0 ? "nothing-to-cancel" : "cancelled", "count", String.valueOf(removed));
        return CommandResult.SUCCESS;
    }
    private void put(Player target, Player requester, Type type) {
        long timeout = core.getService(CoreConfig.class).getConfiguration().getLong("utilities.teleport-requests.timeout-seconds", 120L);
        long expires = timeout <= 0 ? 0L : System.currentTimeMillis() + timeout * 1000L;
        INCOMING.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>())
                .put(requester.getUniqueId(), new Request(requester.getUniqueId(), type, expires));
    }
    private void perform(Player requester, Player target, Type type) {
        Player moving = type == Type.TO_TARGET ? requester : target;
        Player destination = type == Type.TO_TARGET ? target : requester;
        if (canTeleport(moving) && canTeleport(destination)) { UtilityCommand.recordBackLocation(moving); moving.teleport(destination.getLocation()); }
    }
    private boolean canTeleport(Player player) {
        me.gdib.core.modules.combat.api.CombatService combat = core.getOptionalService(me.gdib.core.modules.combat.api.CombatService.class).orElse(null);
        if (combat != null && combat.isInCombat(player) && !player.hasPermission("gdib.combat.bypass.commands")) {
            player.sendMessage(core.getService(MessageManager.class).get("combat.command-blocked")); return false;
        }
        return true;
    }
    private Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player) return (Player) sender;
        sender.sendMessage(core.getService(MessageManager.class).get("general.player-only")); return null;
    }
    private Player find(CommandSender sender, String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p == null) sender.sendMessage(core.getService(MessageManager.class).get("general.player-not-found", values("player", name)));
        return p;
    }
    private boolean permission(CommandSender sender, String suffix) {
        return sender.hasPermission("gdib.command." + suffix);
    }
    private void msg(CommandSender sender, String key, String... pairs) {
        sender.sendMessage(core.getService(MessageManager.class).get("utilities.teleport." + key, values(pairs)));
    }
    private Map<String,String> values(String... pairs) {
        Map<String,String> map = new LinkedHashMap<>();
        for (int i=0; i+1<pairs.length; i+=2) map.put(pairs[i], pairs[i+1]);
        return map;
    }
    private void prune(UUID target) {
        LinkedHashMap<UUID,Request> requests = INCOMING.get(target);
        if (requests != null) { requests.values().removeIf(Request::expired); if (requests.isEmpty()) INCOMING.remove(target); }
    }
    @EventHandler public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        INCOMING.remove(id); AUTO_ACCEPT.remove(id);
        for (Map.Entry<UUID,LinkedHashMap<UUID,Request>> entry : INCOMING.entrySet()) {
            entry.getValue().remove(id);
            if (entry.getValue().isEmpty()) INCOMING.remove(entry.getKey());
        }
    }
    public static void clearRuntimeState() { INCOMING.clear(); AUTO_ACCEPT.clear(); }
    private static final class Request {
        final UUID requester; final Type type; final long expiresAt;
        Request(UUID requester, Type type, long expiresAt) { this.requester=requester; this.type=type; this.expiresAt=expiresAt; }
        boolean expired() { return expiresAt > 0L && System.currentTimeMillis() > expiresAt; }
    }
}
