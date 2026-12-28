package me.gdib.core.modules.koth.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.koth.model.KothDefinition;
import me.gdib.core.modules.koth.service.KothClaimMenuManager;
import me.gdib.core.modules.koth.service.KothManager;
import me.gdib.core.modules.koth.service.KothRewardMenuManager;
import me.gdib.core.modules.koth.service.KothScheduleManager;

/** Root command for player-facing KoTH information and administrator management. */
public final class KothCommand implements CoreCommand {

    private final KothManager manager;
    private final KothScheduleManager schedules;
    private final KothRewardMenuManager rewardMenus;
    private final KothClaimMenuManager claimMenus;
    private final MessageManager messages;

    public KothCommand(KothManager manager, KothScheduleManager schedules, KothRewardMenuManager rewardMenus,
            KothClaimMenuManager claimMenus, MessageManager messages) {
        this.manager = manager;
        this.schedules = schedules;
        this.rewardMenus = rewardMenus;
        this.claimMenus = claimMenus;
        this.messages = messages;
    }

    @Override public String getName() { return "koth"; }
    @Override public String getDescription() { return "KoTH arena management and events."; }
    @Override public String getUsage() { return "/koth help [page]"; }

    @Override
    public String getUsage(CommandContext context) {
        if (context == null || context.getArgumentCount() == 0) return getUsage();
        String sub = context.getArgument(0) == null ? "" : context.getArgument(0).toLowerCase(Locale.ROOT);
        switch (sub) {
        case "help": return "/koth help [page]";
        case "create": return "/koth create <name>";
        case "delete": return "/koth delete <name>";
        case "rename": return "/koth rename <name> <new>";
        case "enable": return "/koth enable <name>";
        case "disable": return "/koth disable <name>";
        case "wand": return "/koth wand <name>";
        case "rewards": return "/koth rewards <name>";
        case "loot": return "/koth loot <name>";
        case "start": return "/koth start <name> [capture] [max]";
        case "stop": return "/koth stop <name>";
        case "time": return "/koth time <set|add|remove> <name> <capture|maximum> <duration>";
        case "points": return "/koth points <set|reset> <name> [amount]";
        case "teleport": case "tp": return "/koth teleport <name>";
        case "information": case "info": case "show": return "/koth information <name>";
        case "list": return "/koth list [page]";
        case "cmd":
            String action = context.getArgument(1);
            if (action == null) return "/koth cmd <add|remove|list> <name> [command|id]";
            if ("add".equalsIgnoreCase(action)) return "/koth cmd add <name> <command>";
            if ("remove".equalsIgnoreCase(action)) return "/koth cmd remove <name> <id>";
            if ("list".equalsIgnoreCase(action)) return "/koth cmd list <name>";
            return "/koth cmd <add|remove|list> <name> [command|id]";
        case "schedule":
            String scheduleAction = context.getArgument(1);
            if (scheduleAction == null) return "/koth schedule [list|create|delete]";
            if ("create".equalsIgnoreCase(scheduleAction)) return "/koth schedule create <name> <day> <HH:MM> [capture] [max]";
            if ("delete".equalsIgnoreCase(scheduleAction)) return "/koth schedule delete <id>";
            if ("edit".equalsIgnoreCase(scheduleAction)) return "/koth schedule edit <id> <day|time|capture|maximum> <value>";
            return "/koth schedule list";
        case "claim": return "/koth claim";
        default: return getUsage();
        }
    }

    @Override
    public CommandResult execute(CommandContext context) {
        CommandSender sender = context.getSender();
        String subcommand = context.getArgument(0);

        if (subcommand == null || subcommand.equalsIgnoreCase("help")) {
            return showHelp(sender, context.getArgument(1));
        }

        try {
            switch (subcommand.toLowerCase(Locale.ROOT)) {
            case "create":
                if (!sender.hasPermission("gdibcore.koth.create")) return CommandResult.NO_PERMISSION;
                if (context.getArgument(1) == null) return CommandResult.USAGE_ERROR;
                manager.create(context.getArgument(1));
                sender.sendMessage(messages.get("koth.create.success", java.util.Collections.singletonMap("koth", context.getArgument(1))));
                return CommandResult.SUCCESS;

            case "delete": {
                if (!sender.hasPermission("gdibcore.koth.delete")) return CommandResult.NO_PERMISSION;
                KothDefinition koth = required(context.getArgument(1));
                rewardMenus.closeFor(koth);
                schedules.deleteForKoth(koth.getId());
                manager.delete(koth);
                sender.sendMessage(messages.get("koth.delete.success", java.util.Collections.singletonMap("koth", koth.getName())));
                return CommandResult.SUCCESS;
            }

            case "rename": {
                if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
                if (context.getArgument(1) == null || context.getArgument(2) == null) return CommandResult.USAGE_ERROR;
                KothDefinition koth = required(context.getArgument(1));
                String oldName = koth.getName();
                manager.rename(koth, context.getArgument(2));
                Map<String,String> values = new HashMap<>();
                values.put("old", oldName);
                values.put("koth", koth.getName());
                sender.sendMessage(messages.get("koth.rename.success", values));
                return CommandResult.SUCCESS;
            }

            case "enable":
            case "disable": {
                if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
                KothDefinition koth = required(context.getArgument(1));
                boolean enable = subcommand.equalsIgnoreCase("enable");
                if (!enable) manager.stop(koth.getId(), true);
                koth.setEnabled(enable);
                sender.sendMessage(messages.get(enable ? "koth.enable.success" : "koth.disable.success", java.util.Collections.singletonMap("koth", koth.getName())));
                return CommandResult.SUCCESS;
            }

            case "start": {
                if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
                KothDefinition koth = required(context.getArgument(1));
                int capture = koth.getCaptureSeconds();
                int maximum = koth.getMaxDurationSeconds();
                if (context.getArgumentCount() > 4) return CommandResult.USAGE_ERROR;
                if (context.getArgument(2) != null || context.getArgument(3) != null) {
                    if (context.getArgument(2) == null || context.getArgument(3) == null)
                        return CommandResult.USAGE_ERROR;
                    capture = Integer.parseInt(context.getArgument(2));
                    maximum = Integer.parseInt(context.getArgument(3));
                }
                manager.start(koth, capture, maximum);
                sender.sendMessage(messages.get("koth.start.success", java.util.Collections.singletonMap("koth", koth.getName())));
                return CommandResult.SUCCESS;
            }

            case "stop": {
                if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
                KothDefinition koth = required(context.getArgument(1));
                manager.stop(koth.getId(), true);
                sender.sendMessage(messages.get("koth.stop.success", java.util.Collections.singletonMap("koth", koth.getName())));
                return CommandResult.SUCCESS;
            }

            case "wand": {
                if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
                if (!(sender instanceof Player)) return CommandResult.ERROR;
                manager.giveWand((Player) sender, required(context.getArgument(1)));
                sender.sendMessage(messages.get("koth.wand.received"));
                return CommandResult.SUCCESS;
            }

            case "rewards":
            case "loot": {
                boolean editable = subcommand.equalsIgnoreCase("rewards");
                String permission = editable ? "gdibcore.koth.rewards" : "gdibcore.koth.loot";
                if (!sender.hasPermission(permission)) return CommandResult.NO_PERMISSION;
                if (!(sender instanceof Player)) return CommandResult.ERROR;
                rewardMenus.open((Player) sender, required(context.getArgument(1)), editable);
                return CommandResult.SUCCESS;
            }

            case "cmd":
                return editRewardCommand(sender, context);

            case "claim":
                if (!sender.hasPermission("gdibcore.koth.claim")) return CommandResult.NO_PERMISSION;
                if (!(sender instanceof Player)) return CommandResult.ERROR;
                claimMenus.open((Player) sender);
                return CommandResult.SUCCESS;

            case "teleport":
            case "tp": {
                if (!sender.hasPermission("gdibcore.koth.teleport")) return CommandResult.NO_PERMISSION;
                if (!(sender instanceof Player)) return CommandResult.ERROR;
                KothDefinition koth = required(context.getArgument(1));
                Location center = koth.getCenter();
                if (center == null) throw new IllegalStateException("This KoTH has no configured region.");
                ((Player) sender).teleport(center.add(0.5, 1.0, 0.5));
                sender.sendMessage(messages.get("koth.teleport.success", java.util.Collections.singletonMap("koth", koth.getName())));
                return CommandResult.SUCCESS;
            }

            case "information":
            case "info":
            case "show":
                return showInformation(sender, context.getArgument(1));

            case "time":
                return handleTime(sender, context);
            case "points":
                return handlePoints(sender, context);
            case "schedule":
                return handleSchedule(sender, context);

            case "list":
                return listKoths(sender, context.getArgument(1));

            default:
                return showHelp(sender, null);
            }
        } catch (NumberFormatException exception) {
            sendKoTHError(sender, "invalid-number");
            return CommandResult.SUCCESS;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            if ("Missing KoTH name.".equals(exception.getMessage())) return CommandResult.USAGE_ERROR;
            sendKoTHError(sender, exception.getMessage());
            return CommandResult.SUCCESS;
        }
    }


    private void sendKoTHError(CommandSender sender, String reason) {
        String path;
        if ("invalid-name".equals(reason)) path = "koth.errors.invalid-name";
        else if ("name-taken".equals(reason)) path = "koth.errors.name-taken";
        else if ("Unknown KoTH.".equals(reason) || "Unknown KoTH".equals(reason)) path = "koth.errors.koth-not-found";
        else if ("This KoTH has no configured region.".equals(reason)) path = "koth.errors.no-region";
        else if ("KoTH must be enabled and have a configured region.".equals(reason)) path = "koth.errors.disabled";
        else if ("KoTH integrations are still initializing. Try again shortly.".equals(reason)) path = "koth.errors.loading";
        else if ("This KoTH is already active.".equals(reason)) path = "koth.errors.active";
        else if ("Maximum duration must be greater than or equal to capture duration.".equals(reason)) path = "koth.errors.invalid-duration";
        else if ("Invalid KoTH duration.".equals(reason)) path = "koth.errors.invalid-number";
        else if ("No event is currently active for this KoTH.".equals(reason)) path = "koth.errors.no-active-event";
        else if ("No player is currently capturing this KoTH.".equals(reason)) path = "koth.errors.no-active-capture";
        else if ("Invalid KoTH points.".equals(reason)) path = "koth.errors.invalid-points";
        else if ("Invalid schedule property.".equals(reason)) path = "koth.errors.invalid-schedule-property";
        else if ("The active KoTH limit has been reached.".equals(reason)) path = "koth.errors.active-limit";
        else if ("Invalid day or time. Use MONDAY-SUNDAY, DAILY and HH:MM.".equals(reason)) path = "koth.errors.invalid-schedule";
        else if ("This schedule already exists.".equals(reason)) path = "koth.errors.duplicate-schedule";
        else if ("Unknown schedule ID.".equals(reason)) {
            sender.sendMessage(messages.get("koth.errors.unknown-id", Collections.singletonMap("type", "schedule")));
            return;
        } else if ("Unknown reward command ID.".equals(reason)) {
            sender.sendMessage(messages.get("koth.errors.unknown-id", Collections.singletonMap("type", "reward command")));
            return;
        }
        else if ("Page does not exist.".equals(reason)) path = "general.page-not-found";
        else if ("invalid-number".equals(reason)) path = "koth.errors.invalid-number";
        else path = "koth.errors.koth-not-found";
        sender.sendMessage(messages.get(path));
    }

    private CommandResult showHelp(CommandSender sender, String pageArgument) {
        if (!sender.hasPermission("gdibcore.koth.admin")) return CommandResult.NO_PERMISSION;
        int page = 1;
        try {
            if (pageArgument != null) page = Integer.parseInt(pageArgument);
        } catch (NumberFormatException exception) {
            page = -1;
        }
        int maxPage = messages.getSequentialPageCount("koth.help", "page-");
        if (page < 1 || page > maxPage) {
            sender.sendMessage(messages.get("general.page-not-found"));
            return CommandResult.SUCCESS;
        }
        for (String line : messages.getList("koth.help.page-" + page)) sender.sendMessage(line);
        return CommandResult.SUCCESS;
    }

    private CommandResult editRewardCommand(CommandSender sender, CommandContext context) {
        if (!sender.hasPermission("gdibcore.koth.rewards")) return CommandResult.NO_PERMISSION;
        String action = context.getArgument(1);
        KothDefinition koth = required(context.getArgument(2));
        FileConfiguration yaml = koth.getYaml();

        if ("add".equalsIgnoreCase(action)) {
            if (context.getArgumentCount() < 4) return CommandResult.USAGE_ERROR;
            StringBuilder command = new StringBuilder();
            for (int index = 3; index < context.getArgumentCount(); index++) {
                if (command.length() > 0) command.append(' ');
                command.append(context.getArgument(index));
            }
            ConfigurationSection section = yaml.getConfigurationSection("rewards.commands");
            if (section == null) section = yaml.createSection("rewards.commands");
            int id = 1;
            while (section.contains(String.valueOf(id))) id++;
            section.set(String.valueOf(id), command.toString());
            koth.save();
            sender.sendMessage(messages.get("koth.rewards.command-added", java.util.Collections.singletonMap("id", String.valueOf(id))));
            return CommandResult.SUCCESS;
        }

        if ("remove".equalsIgnoreCase(action)) {
            String id = context.getArgument(3);
            if (id == null) return CommandResult.USAGE_ERROR;
            if (!yaml.contains("rewards.commands." + id))
                throw new IllegalArgumentException("Unknown reward command ID.");
            yaml.set("rewards.commands." + id, null);
            koth.save();
            sender.sendMessage(messages.get("koth.rewards.command-removed"));
            return CommandResult.SUCCESS;
        }

        if ("list".equalsIgnoreCase(action)) {
            ConfigurationSection section = yaml.getConfigurationSection("rewards.commands");
            List<String> ids = section == null ? Collections.emptyList() : new ArrayList<>(section.getKeys(false));
            ids.sort(Comparator.comparingInt(id -> {
                try { return Integer.parseInt(id); } catch (NumberFormatException ex) { return Integer.MAX_VALUE; }
            }));
            for (String line : messages.getList("koth.rewards.format")) {
                if ("{entries}".equals(line)) {
                    if (ids.isEmpty()) {
                        sender.sendMessage(messages.get("koth.rewards.empty"));
                    } else {
                        for (String id : ids) {
                            Map<String,String> values = new HashMap<>();
                            values.put("id", id);
                            values.put("koth", koth.getName());
                            values.put("command", section.getString(id, ""));
                            sender.sendMessage(messages.get("koth.rewards.entry", values));
                        }
                    }
                } else {
                    sender.sendMessage(messages.format(line, Collections.singletonMap("koth", koth.getName())));
                }
            }
            return CommandResult.SUCCESS;
        }

        return CommandResult.USAGE_ERROR;
    }

    private CommandResult showInformation(CommandSender sender, String name) {
        if (!sender.hasPermission("gdibcore.koth.information")) return CommandResult.NO_PERMISSION;
        KothDefinition koth = required(name);
        KothManager.KothEvent event = manager.getEvent(koth.getId());
        Location center = koth.getCenter();
        Map<String,String> values = new HashMap<>();
        values.put("koth", koth.getName());
        values.put("id", String.valueOf(koth.getId()));
        values.put("status", messages.get(koth.isEnabled() ? "status.enabled" : "status.disabled"));
        values.put("running", messages.get(event == null ? "running.not-started" : "running.in-progress"));
        values.put("x", center == null ? "-" : String.valueOf(center.getBlockX()));
        values.put("y", center == null ? "-" : String.valueOf(center.getBlockY()));
        values.put("z", center == null ? "-" : String.valueOf(center.getBlockZ()));
        values.put("world", center == null ? "Unknown" : center.getWorld().getName());
        values.put("capture_duration", formatDuration(event == null ? koth.getCaptureSeconds() : event.captureSeconds));
        values.put("max_duration", formatDuration(event == null ? koth.getMaxDurationSeconds() : event.maxDurationSeconds));
        boolean hasCapturer = event != null && event.capturer != null;
        Player capturer = hasCapturer ? Bukkit.getPlayer(event.capturer) : null;
        values.put("player", capturer == null ? "Unknown" : capturer.getName());
        me.gdib.core.modules.clans.service.ClanService clans = null;
        if (hasCapturer) {
            clans = contextClans();
        }
        me.gdib.core.modules.clans.model.Clan clan = clans == null || !hasCapturer ? null
                : clans.getClanByMember(event.capturer).orElse(null);
        values.put("clan_name", clan == null ? "&cNone" : clan.getName());
        values.put("clan-tag", clan == null || clan.getTag() == null || clan.getTag().trim().isEmpty()
                ? "&cNone" : clan.getTag());
        values.put("clan-display", clan == null ? "&cNone"
                : (clan.getTag() == null || clan.getTag().trim().isEmpty() ? clan.getName() : clan.getTag()));
        values.put("clan-tab", capturer == null || clan == null ? "&cNone"
                : manager.parsePlaceholders(capturer, "%gdib_clans_tab%"));
        if (event != null && event.capturer != null)
            values.put("capture_time", formatDuration(Math.max(0L, (event.captureEndsAt - System.currentTimeMillis() + 999L) / 1000L)));
        if (event != null)
            values.put("event_time", formatDuration(Math.max(0L, (event.endsAt - System.currentTimeMillis() + 999L) / 1000L)));

        for (String raw : messages.getList("koth.information.format")) {
            if (raw.startsWith("{?") && raw.contains("}")) {
                int close = raw.indexOf('}');
                String condition = raw.substring(2, close);
                String line = raw.substring(close + 1);
                boolean show = "capturer".equals(condition) ? hasCapturer
                        : "clan".equals(condition) ? clan != null
                        : "capture_time".equals(condition) ? hasCapturer
                        : "event_time".equals(condition) ? event != null : false;
                if (!show) continue;
                sendParsed(sender, line, values, capturer);
            } else sendParsed(sender, raw, values, capturer);
        }
        return CommandResult.SUCCESS;
    }

    private me.gdib.core.modules.clans.service.ClanService contextClans() {
        return manager.getClanService();
    }

    private void sendParsed(CommandSender sender, String raw, Map<String,String> values, Player contextPlayer) {
        String line = messages.format(raw, values);
        if (contextPlayer != null) {
            me.gdib.core.common.placeholder.PlaceholderManager parser = contextPlaceholders();
            line = manager.parsePlaceholders(contextPlayer, line);
        }
        sender.sendMessage(org.bukkit.ChatColor.translateAlternateColorCodes('&', line));
    }

    private me.gdib.core.common.placeholder.PlaceholderManager contextPlaceholders() {
        return manager.getPlaceholderManager();
    }

    private String formatDuration(long seconds) {
        long h=seconds/3600L, m=(seconds%3600L)/60L, sec=seconds%60L;
        return h>0?String.format(Locale.ROOT,"%02d:%02d:%02d",h,m,sec):String.format(Locale.ROOT,"%02d:%02d",m,sec);
    }

    private String formatRemaining(long seconds) {
        long days = seconds / 86400L;
        long hours = (seconds % 86400L) / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        long remainingSeconds = seconds % 60L;
        List<String> parts = new ArrayList<>();
        if (days > 0) parts.add(days + "d");
        if (hours > 0) parts.add(hours + "h");
        if (minutes > 0) parts.add(minutes + "m");
        if (remainingSeconds > 0 || parts.isEmpty()) parts.add(remainingSeconds + "s");
        return String.join(" ", parts);
    }

    private CommandResult handleTime(CommandSender sender, CommandContext context) {
        if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
        if (context.getArgumentCount() != 5) return CommandResult.USAGE_ERROR;
        String action = context.getArgument(1);
        String type = context.getArgument(3);
        if (action == null || type == null) return CommandResult.USAGE_ERROR;
        int duration = Integer.parseInt(context.getArgument(4));
        if (duration < 1) throw new IllegalArgumentException("Invalid KoTH duration.");
        KothDefinition koth = required(context.getArgument(2));
        manager.changeTime(koth, type, action, duration);
        Map<String,String> values = new HashMap<>();
        values.put("koth", koth.getName());
        values.put("type", type.toLowerCase(Locale.ROOT));
        values.put("action", action.toLowerCase(Locale.ROOT));
        values.put("duration", formatDuration(duration));
        sender.sendMessage(messages.get("koth.time.updated", values));
        return CommandResult.SUCCESS;
    }

    private CommandResult handlePoints(CommandSender sender, CommandContext context) {
        if (!sender.hasPermission("gdibcore.koth.manage")) return CommandResult.NO_PERMISSION;
        String action = context.getArgument(1);
        if ("set".equalsIgnoreCase(action)) {
            if (context.getArgumentCount() != 4) return CommandResult.USAGE_ERROR;
            KothDefinition koth = required(context.getArgument(2));
            double amount;
            try { amount = Double.parseDouble(context.getArgument(3)); }
            catch (NumberFormatException exception) { throw new IllegalArgumentException("Invalid KoTH points."); }
            if (Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0.0)
                throw new IllegalArgumentException("Invalid KoTH points.");
            koth.setCustomClanPoints(amount);
            Map<String,String> values = new HashMap<>();
            values.put("koth", koth.getName());
            values.put("amount", String.format(Locale.US, "%.2f", amount));
            sender.sendMessage(messages.get("koth.points.set", values));
            return CommandResult.SUCCESS;
        }
        if ("reset".equalsIgnoreCase(action)) {
            if (context.getArgumentCount() != 3) return CommandResult.USAGE_ERROR;
            KothDefinition koth = required(context.getArgument(2));
            koth.resetCustomClanPoints();
            sender.sendMessage(messages.get("koth.points.reset", Collections.singletonMap("koth", koth.getName())));
            return CommandResult.SUCCESS;
        }
        return CommandResult.USAGE_ERROR;
    }

    private CommandResult handleSchedule(CommandSender sender, CommandContext context) {
        String action = context.getArgument(1);
        if (action == null) {
            if (!sender.hasPermission("gdibcore.koth.schedule.view")) return CommandResult.NO_PERMISSION;
            List<KothScheduleManager.Schedule> upcoming = schedules.getUpcoming();
            sendScheduleList(sender, "koth.schedule.upcoming", upcoming, true);
            return CommandResult.SUCCESS;
        }
        if (!sender.hasPermission("gdibcore.koth.schedule")) return CommandResult.NO_PERMISSION;
        if ("list".equalsIgnoreCase(action)) {
            sendScheduleList(sender, "koth.schedule.list", schedules.getAll(), false);
            return CommandResult.SUCCESS;
        }
        if ("create".equalsIgnoreCase(action)) {
            if ((context.getArgumentCount() != 5 && context.getArgumentCount() != 7)
                    || context.getArgument(2) == null || context.getArgument(3) == null || context.getArgument(4) == null)
                return CommandResult.USAGE_ERROR;
            int capture = 0, maximum = 0;
            if (context.getArgument(5) != null || context.getArgument(6) != null) {
                if (context.getArgument(5) == null || context.getArgument(6) == null) return CommandResult.USAGE_ERROR;
                capture = Integer.parseInt(context.getArgument(5));
                maximum = Integer.parseInt(context.getArgument(6));
            }
            KothScheduleManager.Schedule created = schedules.create(context.getArgument(2), context.getArgument(3),
                    context.getArgument(4), capture, maximum);
            sender.sendMessage(messages.get("koth.schedule.created", Collections.singletonMap("id", String.valueOf(created.id))));
            return CommandResult.SUCCESS;
        }
        if ("edit".equalsIgnoreCase(action)) {
            if (context.getArgumentCount() != 5) return CommandResult.USAGE_ERROR;
            int id = Integer.parseInt(context.getArgument(2));
            KothScheduleManager.Schedule edited = schedules.edit(id, context.getArgument(3), context.getArgument(4));
            Map<String,String> values = new HashMap<>();
            values.put("id", String.valueOf(edited.id));
            values.put("property", context.getArgument(3));
            values.put("value", context.getArgument(4));
            sender.sendMessage(messages.get("koth.schedule.edited", values));
            return CommandResult.SUCCESS;
        }
        if ("delete".equalsIgnoreCase(action)) {
            if (context.getArgument(2) == null) return CommandResult.USAGE_ERROR;
            int id = Integer.parseInt(context.getArgument(2));
            if (!schedules.delete(id)) throw new IllegalArgumentException("Unknown schedule ID.");
            sender.sendMessage(messages.get("koth.schedule.deleted"));
            return CommandResult.SUCCESS;
        }
        return CommandResult.USAGE_ERROR;
    }

    private void sendScheduleList(CommandSender sender, String path, List<KothScheduleManager.Schedule> rows, boolean upcoming) {
        if (rows.isEmpty()) {
            sender.sendMessage(messages.get(path + ".empty"));
            return;
        }
        for (String line : messages.getList(path + ".format")) {
            if (!line.contains("{entries}")) sender.sendMessage(line);
            else {
                for (KothScheduleManager.Schedule schedule : rows) {
                    KothDefinition koth = manager.get(schedule.kothId);
                    Map<String,String> values = new HashMap<>();
                    values.put("id", String.valueOf(schedule.id));
                    values.put("koth", koth == null ? "Unknown" : koth.getName());
                    values.put("day", schedule.day);
                    values.put("time", schedule.time);
                    values.put("capture_duration", formatDuration(schedule.captureSeconds > 0 ? schedule.captureSeconds
                            : (koth == null ? 0 : koth.getCaptureSeconds())));
                    values.put("max_duration", formatDuration(schedule.maxDurationSeconds > 0 ? schedule.maxDurationSeconds
                            : (koth == null ? 0 : koth.getMaxDurationSeconds())));
                    values.put("remaining", schedule.getNextRun() == null ? "Unknown" :
                            formatRemaining(Math.max(0L, java.time.Duration.between(java.time.ZonedDateTime.now(), schedule.getNextRun()).getSeconds())));
                    sender.sendMessage(messages.get(path + ".entry", values));
                }
            }
        }
    }

    private CommandResult listKoths(CommandSender sender, String pageArgument) {
        if (!sender.hasPermission("gdibcore.koth.list")) return CommandResult.NO_PERMISSION;
        List<KothDefinition> all = new ArrayList<>(manager.getDefinitions());
        all.sort(Comparator.comparing(KothDefinition::getName, String.CASE_INSENSITIVE_ORDER));
        int page = 1;
        try { if (pageArgument != null) page = Integer.parseInt(pageArgument); }
        catch (NumberFormatException exception) { return showHelp(sender, null); }
        int pages = Math.max(1, (all.size() + 9) / 10);
        if (page < 1 || page > pages) throw new IllegalArgumentException("Page does not exist.");
        if (all.isEmpty()) { sender.sendMessage(messages.get("koth.list.empty")); return CommandResult.SUCCESS; }
        for (String line : messages.getList("koth.list.format")) {
            if ("{entries}".equals(line)) {
                for (int index = (page - 1) * 10; index < Math.min(page * 10, all.size()); index++) {
                    KothDefinition koth = all.get(index);
                    Map<String,String> values = new HashMap<>();
                    values.put("pos", String.valueOf(index + 1));
                    values.put("koth", koth.getName());
                    values.put("status", manager.isActive(koth.getId()) ? "&aActive" : (koth.isEnabled() ? "&aEnabled" : "&cDisabled"));
                    sender.sendMessage(messages.get("koth.list.entry", values));
                }
            } else if (line.contains("<max>")) {
                Map<String,String> values = new HashMap<>();
                values.put("page", String.valueOf(page));
                values.put("max", String.valueOf(pages));
                sender.sendMessage(messages.format(line, values));
            } else {
                sender.sendMessage(messages.format(line));
            }
        }
        return CommandResult.SUCCESS;
    }

    private KothDefinition required(String name) {
        if (name == null) throw new IllegalArgumentException("Missing KoTH name.");
        KothDefinition koth = manager.getByName(name);
        if (koth == null) throw new IllegalArgumentException("Unknown KoTH.");
        return koth;
    }

    @Override
    public List<String> tabComplete(CommandContext context) {
        CommandSender sender = context.getSender();
        if (context.getArgumentCount() == 1) {
            List<String> options = new ArrayList<>();
            if (sender.hasPermission("gdibcore.koth.admin")) options.add("help");
            if (sender.hasPermission("gdibcore.koth.create")) options.add("create");
            if (sender.hasPermission("gdibcore.koth.manage")) options.add("rename");
            if (sender.hasPermission("gdibcore.koth.delete")) options.add("delete");
            if (sender.hasPermission("gdibcore.koth.manage"))
                options.addAll(Arrays.asList("enable", "disable", "start", "stop", "wand", "time", "points"));
            if (sender.hasPermission("gdibcore.koth.rewards")) options.addAll(Arrays.asList("rewards", "cmd"));
            if (sender.hasPermission("gdibcore.koth.loot")) options.add("loot");
            if (sender.hasPermission("gdibcore.koth.teleport")) options.addAll(Arrays.asList("teleport", "tp"));
            if (sender.hasPermission("gdibcore.koth.information")) options.addAll(Arrays.asList("information", "info", "show"));
            if (sender.hasPermission("gdibcore.koth.schedule.view") || sender.hasPermission("gdibcore.koth.schedule"))
                options.add("schedule");
            if (sender.hasPermission("gdibcore.koth.list")) options.add("list");
            if (sender.hasPermission("gdibcore.koth.claim")) options.add("claim");
            return options;
        }
        if (context.getArgumentCount() == 2 && Arrays.asList("delete", "enable", "disable", "start", "stop", "wand",
                "rewards", "loot", "teleport", "tp", "information", "info", "show", "rename").contains(context.getArgument(0).toLowerCase(Locale.ROOT))) {
            List<String> names = new ArrayList<>();
            for (KothDefinition koth : manager.getDefinitions()) names.add(koth.getName());
            return names;
        }
        if (context.getArgumentCount() == 2 && "schedule".equalsIgnoreCase(context.getArgument(0))) {
            List<String> options = new ArrayList<>();
            if (sender.hasPermission("gdibcore.koth.schedule")) options.addAll(Arrays.asList("list", "create", "edit", "delete"));
            return options;
        }
        if (context.getArgumentCount() == 2 && "cmd".equalsIgnoreCase(context.getArgument(0)))
            return sender.hasPermission("gdibcore.koth.rewards") ? Arrays.asList("add", "remove", "list") : Collections.emptyList();
        if (context.getArgumentCount() == 3 && "cmd".equalsIgnoreCase(context.getArgument(0))
                && Arrays.asList("add", "remove", "list").contains(context.getArgument(1).toLowerCase(Locale.ROOT))) {
            List<String> names = new ArrayList<>();
            for (KothDefinition koth : manager.getDefinitions()) names.add(koth.getName());
            return names;
        }
        if (context.getArgumentCount() == 3 && "schedule".equalsIgnoreCase(context.getArgument(0))
                && "create".equalsIgnoreCase(context.getArgument(1))) {
            List<String> names = new ArrayList<>();
            for (KothDefinition koth : manager.getDefinitions()) names.add(koth.getName());
            return names;
        }
        if (context.getArgumentCount() == 4 && "schedule".equalsIgnoreCase(context.getArgument(0))
                && "create".equalsIgnoreCase(context.getArgument(1)))
            return Arrays.asList("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY", "DAILY");
        if (context.getArgumentCount() == 3 && "schedule".equalsIgnoreCase(context.getArgument(0))
                && "edit".equalsIgnoreCase(context.getArgument(1))) {
            List<String> ids = new ArrayList<>();
            for (KothScheduleManager.Schedule schedule : schedules.getAll()) ids.add(String.valueOf(schedule.id));
            return ids;
        }
        if (context.getArgumentCount() == 4 && "schedule".equalsIgnoreCase(context.getArgument(0))
                && "edit".equalsIgnoreCase(context.getArgument(1)))
            return Arrays.asList("day", "time", "capture", "maximum");
        if (context.getArgumentCount() == 2 && "time".equalsIgnoreCase(context.getArgument(0)))
            return Arrays.asList("set", "add", "remove");
        if (context.getArgumentCount() == 3 && "time".equalsIgnoreCase(context.getArgument(0))) {
            List<String> names = new ArrayList<>();
            for (KothDefinition koth : manager.getDefinitions()) names.add(koth.getName());
            return names;
        }
        if (context.getArgumentCount() == 4 && "time".equalsIgnoreCase(context.getArgument(0)))
            return Arrays.asList("capture", "maximum");
        if (context.getArgumentCount() == 2 && "points".equalsIgnoreCase(context.getArgument(0)))
            return Arrays.asList("set", "reset");
        if (context.getArgumentCount() == 3 && "points".equalsIgnoreCase(context.getArgument(0))) {
            List<String> names = new ArrayList<>();
            for (KothDefinition koth : manager.getDefinitions()) names.add(koth.getName());
            return names;
        }
        return Collections.emptyList();
    }
}
