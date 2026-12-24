package me.gdib.core.modules.clans.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.modules.clans.config.ClanRanksConfig;
import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.model.ClanMember;
import me.gdib.core.modules.clans.model.ClanRank;
import me.gdib.core.modules.clans.listener.ClanChatListener;
import me.gdib.core.modules.clans.service.ClanRallyService;
import me.gdib.core.modules.clans.service.ClanService;

/** Staff-only administrative operations for clan aggregates. */
public final class ClanAdminCommand implements CoreCommand {
	private static final String PERMISSION = "gdib.command.clanadmin";
	private static final List<String> EDITABLE_STATS = Collections
			.unmodifiableList(Arrays.asList("kills", "deaths", "koths", "points", "xp", "level"));

	private final ClanService clans;
	private final ClanRanksConfig ranks;
	private final ClansConfig config;
	private final CoreConfig coreConfig;
	private final MessageManager messages;
	private final ClanChatListener chatListener;
	private final ClanRallyService rallyService;
	private final Map<String, PendingConfirmation> confirmations = new HashMap<>();

	private static final class PendingConfirmation {
		private final String fingerprint;
		private final long expiresAt;
		private final CommandSender sender;

		private PendingConfirmation(String fingerprint, long expiresAt, CommandSender sender) {
			this.fingerprint = fingerprint;
			this.expiresAt = expiresAt;
			this.sender = sender;
		}
	}

	public ClanAdminCommand(ClanService clans, ClanRanksConfig ranks, ClansConfig config, CoreConfig coreConfig,
			MessageManager messages, ClanChatListener chatListener, ClanRallyService rallyService) {
		this.clans = clans;
		this.ranks = ranks;
		this.config = config;
		this.coreConfig = coreConfig;
		this.messages = messages;
		this.chatListener = chatListener;
		this.rallyService = rallyService;
	}

	@Override
	public String getName() {
		return "clanadmin";
	}

	@Override
	public String getDescription() {
		return "Administrate clans, members, relations and statistics.";
	}

	@Override
	public String getUsage() {
		return "/clanadmin help [page]";
	}

	@Override
	public String getUsage(CommandContext context) {
		if (context == null || context.getArgumentCount() == 0)
			return getUsage();
		String sub = lower(context.getArgument(0));
		switch (sub) {
		case "help":
			return "/clanadmin help [page]";
		case "delete":
			return "/clanadmin delete <clan>";
		case "rename":
			return "/clanadmin rename <clan> <name>";
		case "tag":
			return "/clanadmin tag <clan> <tag|clear>";
		case "add":
			return "/clanadmin add <clan> <player>";
		case "kick":
			return "/clanadmin kick <clan> <player>";
		case "setrank":
			return "/clanadmin setrank <clan> <player> <rank>";
		case "ally":
			return "/clanadmin ally <clan> <target>";
		case "break":
			return "/clanadmin break ally <clan> <target>";
		case "pvp":
			return "/clanadmin pvp <clan>";
		case "statistics":
		case "stats":
			return "/clanadmin statistics <clan> <stat> <set|add|remove> <amount>";
		case "reset":
			return "/clanadmin reset <clan> [stat]";
		case "slots":
			return "/clanadmin slots <clan> <add|remove|set> <amount>";
		default:
			return getUsage();
		}
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!sender.hasPermission(PERMISSION))
			return CommandResult.NO_PERMISSION;
		if (!clans.isReady()) {
			send(sender, "clans.errors.clan-loading");
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() == 0)
			return help(sender, 1);
		String sub = lower(context.getArgument(0));
		if ("help".equals(sub)) {
			if (context.getArgumentCount() > 2)
				return CommandResult.USAGE_ERROR;
			int page = 1;
			if (context.getArgumentCount() == 2) {
				try {
					page = Integer.parseInt(context.getArgument(1));
				} catch (NumberFormatException ex) {
					send(sender, "clans.errors.page-out-of-range");
					return CommandResult.SUCCESS;
				}
			}
			return help(sender, page);
		}
		try {
			switch (sub) {
			case "delete":
				return delete(context);
			case "rename":
				return rename(context);
			case "tag":
				return tag(context);
			case "add":
				return add(context);
			case "kick":
				return kick(context);
			case "setrank":
				return setRank(context);
			case "ally":
				return ally(context);
			case "break":
				return breakAlliance(context);
			case "pvp":
				return pvp(context);
			case "statistics":
			case "stats":
				return stats(context);
			case "reset":
				return reset(context);
			case "slots":
				return slots(context);
			default:
				return help(sender, 1);
			}
		} catch (IllegalStateException | IllegalArgumentException ex) {
			sendError(sender, rootMessage(ex));
			return CommandResult.SUCCESS;
		}
	}

	private CommandResult delete(CommandContext c) {
		if (c.getArgumentCount() != 2)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		return confirm(c, () -> clans.adminDeleteClan(clan.getName()), () -> {
			for (ClanMember member : clan.getMembers().values())
				chatListener.clear(member.getUniqueId());
			rallyService.remove(clan.getUniqueId());
			for (Clan remaining : clans.getAllClans())
				chatListener.onAlliesChanged(remaining);
			send(c.getSender(), "clans.admin.delete.success", map("clan", clan.getName()));
		});
	}

	private CommandResult rename(CommandContext c) {
		if (c.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		String name = c.getArgument(2);
		if (!clans.isNameValid(name, config.getNameMinLength(), config.getNameMaxLength())) {
			send(c.getSender(), "clans.general.invalid-name");
			return CommandResult.SUCCESS;
		}
		if (clans.getClanByName(name).isPresent()
				&& !clan.getUniqueId().equals(clans.getClanByName(name).get().getUniqueId())) {
			send(c.getSender(), "clans.general.name-taken");
			return CommandResult.SUCCESS;
		}
		return confirm(c, () -> clans.renameClan(clan.getUniqueId(), name),
				() -> send(c.getSender(), "clans.admin.rename.success", map("clan", clan.getName(), "name", name)));
	}

	private CommandResult tag(CommandContext c) {
		if (c.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		String tag = c.getArgument(2);
		if ("clear".equalsIgnoreCase(tag)) {
			return confirm(c, () -> clans.setTag(clan.getUniqueId(), null),
					() -> send(c.getSender(), "clans.admin.tag.cleared", map("clan", clan.getName())));
		}
		if (!clans.isTagValid(tag, config.getTagMinLength(), config.getTagMaxLength(), config.getDeniedTagColors())) {
			send(c.getSender(), "clans.tag.invalid",
					map("min", config.getTagMinLength(), "max", config.getTagMaxLength()));
			return CommandResult.SUCCESS;
		}
		return confirm(c, () -> clans.setTag(clan.getUniqueId(), tag),
				() -> send(c.getSender(), "clans.admin.tag.success", map("clan", clan.getName(), "tag", tag)));
	}

	private CommandResult add(CommandContext c) {
		if (c.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		OfflinePlayer target = resolveOffline(c.getArgument(2));
		Clan existingClan = clans.getClanByMember(target.getUniqueId()).orElse(null);
		if (existingClan != null) {
			send(c.getSender(), "clans.admin.errors.target-already-member",
					map("player", safeName(target, c.getArgument(2)), "clan", existingClan.getName()));
			return CommandResult.SUCCESS;
		}
		String targetName = safeName(target, c.getArgument(2));
		return confirm(c, () -> clans.adminAddMember(clan.getName(), target.getUniqueId(), targetName),
				() -> send(c.getSender(), "clans.admin.members.added",
						map("clan", clan.getName(), "player", targetName)));
	}

	private CommandResult kick(CommandContext c) {
		if (c.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		ClanMember member = findMember(clan, c.getArgument(2));
		if (member == null) {
			send(c.getSender(), "clans.members.not-member");
			return CommandResult.SUCCESS;
		}
		if (clan.getLeaderId().equals(member.getUniqueId())) {
			send(c.getSender(), "clans.admin.errors.cannot-kick-leader");
			return CommandResult.SUCCESS;
		}
		String targetName = member.getName();
		return confirm(c, () -> clans.adminKickMember(clan.getName(), member.getUniqueId(),
				config.isRemoveContributedPointsOnLeave()), () -> {
					chatListener.clear(member.getUniqueId());
					String actorName = c.getSender().getName();
					Player onlineTarget = Bukkit.getPlayer(member.getUniqueId());
					if (onlineTarget != null)
						send(onlineTarget, "clans.members.kicked", map("clan", clan.getName(), "player", actorName));
					send(c.getSender(), "clans.admin.members.kicked",
							map("clan", clan.getName(), "player", targetName));
					if (c.getSender() instanceof Player)
						broadcast(clan, "clans.members.kicked-broadcast",
								map("member", targetName, "player", actorName), member.getUniqueId(),
								((Player) c.getSender()).getUniqueId());
					else
						broadcast(clan, "clans.members.kicked-broadcast",
								map("member", targetName, "player", actorName), member.getUniqueId());
				});
	}

	private CommandResult setRank(CommandContext c) {
		if (c.getArgumentCount() != 4)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		ClanMember member = findMember(clan, c.getArgument(2));
		if (member == null) {
			send(c.getSender(), "clans.members.not-member");
			return CommandResult.SUCCESS;
		}
		ClanRank rank = ranks.getRank(c.getArgument(3));
		if (rank == null) {
			send(c.getSender(), "clans.errors.invalid-rank");
			return CommandResult.SUCCESS;
		}
		String targetName = member.getName();
		return confirm(c, () -> clans.adminSetRank(clan.getName(), member.getUniqueId(), rank.getId()),
				() -> send(c.getSender(), "clans.admin.ranks.updated",
						map("clan", clan.getName(), "player", targetName, "rank", rank.getDisplayName())));
	}

	private CommandResult ally(CommandContext c) {
		if (c.getArgumentCount() != 3)
			return CommandResult.USAGE_ERROR;
		Clan first = requireClan(c.getArgument(1));
		Clan second = requireClan(c.getArgument(2));
		return confirm(c, () -> clans.adminForceAlliance(first.getName(), second.getName()), () -> send(c.getSender(),
				"clans.admin.relations.allied", map("clan", first.getName(), "target", second.getName())));
	}

	private CommandResult breakAlliance(CommandContext c) {
		if (c.getArgumentCount() != 4 || !"ally".equalsIgnoreCase(c.getArgument(1)))
			return CommandResult.USAGE_ERROR;
		Clan first = requireClan(c.getArgument(2));
		Clan second = requireClan(c.getArgument(3));
		return confirm(c, () -> clans.adminBreakAlliance(first.getName(), second.getName()), () -> {
			chatListener.onAlliesChanged(clans.getClan(first.getUniqueId()).orElse(first));
			chatListener.onAlliesChanged(clans.getClan(second.getUniqueId()).orElse(second));
			send(c.getSender(), "clans.admin.relations.unallied",
					map("clan", first.getName(), "target", second.getName()));
		});
	}

	private CommandResult pvp(CommandContext c) {
		if (c.getArgumentCount() != 2)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		final boolean[] enabled = new boolean[1];
		return confirm(c, () -> clans.adminTogglePvp(clan.getName()).thenAccept(value -> enabled[0] = value),
				() -> send(c.getSender(),
						enabled[0] ? "clans.admin.combat.pvp-enabled" : "clans.admin.combat.pvp-disabled",
						map("clan", clan.getName())));
	}

	private CommandResult stats(CommandContext c) {
		if (c.getArgumentCount() != 5)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		String stat = normalizeStat(c.getArgument(2));
		String action = lower(c.getArgument(3));
		if (!EDITABLE_STATS.contains(stat)) {
			send(c.getSender(), "clans.admin.errors.invalid-stat", map("stat", c.getArgument(2)));
			return CommandResult.SUCCESS;
		}
		if (!Arrays.asList("set", "add", "remove").contains(action)) {
			send(c.getSender(), "clans.admin.errors.invalid-action", map("action", action));
			return CommandResult.SUCCESS;
		}
		double amount;
		try {
			amount = Double.parseDouble(c.getArgument(4));
			if (!Double.isFinite(amount) || amount < 0.0)
				throw new NumberFormatException();
		} catch (NumberFormatException ex) {
			send(c.getSender(), "general.invalid-number", map("value", c.getArgument(4)));
			return CommandResult.SUCCESS;
		}
		if (!"points".equals(stat) && amount != Math.rint(amount)) {
			send(c.getSender(), "general.invalid-number", map("value", c.getArgument(4)));
			return CommandResult.SUCCESS;
		}
		if ("level".equals(stat) && amount > Integer.MAX_VALUE) {
			send(c.getSender(), "general.invalid-number", map("value", c.getArgument(4)));
			return CommandResult.SUCCESS;
		}
		final double value = amount;
		final String displayValue = amount == Math.rint(amount) ? Long.toString((long) amount)
				: Double.toString(amount);
		return confirm(c, () -> clans.adminUpdateStatistic(clan.getName(), stat, action, value), () -> {
			String path = "clans.admin.statistics." + action + "-success";
			send(c.getSender(), path, map("clan", clan.getName(), "stat", stat, "value", displayValue));
		});
	}

	private CommandResult slots(CommandContext c) {
		if (c.getArgumentCount() != 4)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		String action = lower(c.getArgument(2));
		if (!Arrays.asList("add", "remove", "set").contains(action)) {
			send(c.getSender(), "clans.admin.errors.invalid-slots-action");
			return CommandResult.SUCCESS;
		}
		int amount;
		try {
			amount = Integer.parseInt(c.getArgument(3));
			if (amount <= 0)
				throw new NumberFormatException();
		} catch (NumberFormatException ex) {
			send(c.getSender(), "general.invalid-number", map("value", c.getArgument(3)));
			return CommandResult.SUCCESS;
		}
		int current = clan.getMaxMembers(config.getDefaultMaxMembers());
		final int updated;
		try {
			if ("set".equals(action)) updated = amount;
			else if ("add".equals(action)) updated = Math.addExact(current, amount);
			else updated = Math.subtractExact(current, amount);
		} catch (ArithmeticException ex) {
			send(c.getSender(), "general.invalid-number", map("value", c.getArgument(3)));
			return CommandResult.SUCCESS;
		}
		if (updated < clan.getMemberCount() || updated < 1) {
			send(c.getSender(), "clans.admin.errors.member-capacity-below-current",
					map("members", clan.getMemberCount(), "slots", updated));
			return CommandResult.SUCCESS;
		}
		final int newCapacity = updated;
		return confirm(c, () -> clans.setMaxMembers(clan.getUniqueId(), newCapacity),
				() -> send(c.getSender(), "clans.admin.slots.success",
						map("clan", clan.getName(), "slots", newCapacity, "previous", current)));
	}

	private CommandResult reset(CommandContext c) {
		if (c.getArgumentCount() < 2 || c.getArgumentCount() > 3)
			return CommandResult.USAGE_ERROR;
		Clan clan = requireClan(c.getArgument(1));
		String stat = c.getArgumentCount() == 3 ? normalizeStat(c.getArgument(2)) : null;
		if (stat != null && !EDITABLE_STATS.contains(stat)) {
			send(c.getSender(), "clans.admin.errors.invalid-stat", map("stat", c.getArgument(2)));
			return CommandResult.SUCCESS;
		}
		return confirm(c, () -> clans.adminResetStatistics(clan.getName(), stat),
				() -> send(c.getSender(),
						stat == null ? "clans.admin.statistics.reset" : "clans.admin.statistics.reset-stat",
						map("clan", clan.getName(), "stat", stat == null ? "" : stat)));
	}

	private CommandResult confirm(CommandContext context, java.util.function.Supplier<CompletableFuture<?>> operation,
			Runnable success) {
		CommandSender sender = context.getSender();
        // Console is the trusted executor for configured/admin automation.
        if (!(sender instanceof Player)) {
            try {
                operation.get().whenComplete((value, error) -> Bukkit.getScheduler()
                        .runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
                            if (error != null) sendError(sender, rootMessage(error)); else success.run();
                        }));
            } catch (RuntimeException ex) { sendError(sender, rootMessage(ex)); }
            return CommandResult.SUCCESS;
        }
		String key = senderKey(sender);
		String fingerprint = canonical(context);
		long now = System.currentTimeMillis();
		PendingConfirmation pending = confirmations.get(key);
		if (pending != null && now >= pending.expiresAt) {
			confirmations.remove(key);
			send(sender, "general.confirmation-expired");
			pending = null;
		}
		if (pending == null || !pending.fingerprint.equals(fingerprint)) {
			beginConfirmation(sender, key, fingerprint, canonical(context));
			return CommandResult.SUCCESS;
		}
		confirmations.remove(key);
		try {
			CompletableFuture<?> future = operation.get();
			future.whenComplete((value, error) -> Bukkit.getScheduler()
					.runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
						if (sender instanceof Player && !((Player) sender).isOnline())
							return;
						if (error != null)
							sendError(sender, rootMessage(error));
						else
							success.run();
					}));
		} catch (RuntimeException ex) {
			sendError(sender, rootMessage(ex));
		}
		return CommandResult.SUCCESS;
	}

	private void beginConfirmation(CommandSender sender, String key, String fingerprint, String action) {
		long deadline = System.currentTimeMillis() + coreConfig.getConfirmationTimeoutSeconds() * 1000L;
		PendingConfirmation pending = new PendingConfirmation(fingerprint, deadline, sender);
		confirmations.put(key, pending);
		send(sender, "general.confirmation-required",
				map("seconds", coreConfig.getConfirmationTimeoutSeconds(), "action", action));
		scheduleExpiration(key, pending);
	}

	private void scheduleExpiration(String key, PendingConfirmation pending) {
		long remaining = Math.max(1L, pending.expiresAt - System.currentTimeMillis());
		long ticks = Math.max(1L, (remaining + 49L) / 50L);
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
			if (confirmations.get(key) != pending)
				return;
			if (System.currentTimeMillis() < pending.expiresAt) {
				scheduleExpiration(key, pending);
				return;
			}
			expire(key, pending);
		}, ticks);
	}

	private void expire(String key, PendingConfirmation pending) {
		if (confirmations.get(key) != pending || System.currentTimeMillis() < pending.expiresAt)
			return;
		confirmations.remove(key);
		if (!(pending.sender instanceof Player) || ((Player) pending.sender).isOnline())
			send(pending.sender, "general.confirmation-expired");
	}

	private CommandResult help(CommandSender sender, int page) {
		if (page < 1 || page > 3) {
			send(sender, "clans.errors.page-out-of-range");
			return CommandResult.SUCCESS;
		}
		for (String line : messages.getList("clans.admin.help-" + page))
			sender.sendMessage(line);
		return CommandResult.SUCCESS;
	}

	private Clan requireClan(String name) {
		return clans.getClanByName(name).orElseThrow(() -> new IllegalStateException("clan-not-found"));
	}

	private ClanMember findMember(Clan clan, String name) {
		for (ClanMember member : clan.getMembers().values())
			if (member.getName().equalsIgnoreCase(name) || member.getUniqueId().toString().equalsIgnoreCase(name))
				return member;
		return null;
	}

	@SuppressWarnings("deprecation")
	private OfflinePlayer resolveOffline(String name) {
		Player online = Bukkit.getPlayerExact(name);
		return online != null ? online : Bukkit.getOfflinePlayer(name);
	}

	private String safeName(OfflinePlayer player, String fallback) {
		return player.getName() == null ? fallback : player.getName();
	}

	private String normalizeStat(String stat) {
		String value = lower(stat).replace('_', '-');
		if ("koth".equals(value) || "koth-captures".equals(value))
			return "koths";
		if ("total-xp".equals(value))
			return "xp";
		return value;
	}

	private String canonical(CommandContext c) {
		StringBuilder value = new StringBuilder("/clanadmin");
		for (String arg : c.getArguments())
			value.append(' ').append(arg);
		return value.toString().toLowerCase(Locale.ROOT);
	}

	private String senderKey(CommandSender sender) {
		return sender instanceof Player ? ((Player) sender).getUniqueId().toString() : "console:" + sender.getName();
	}

	private String lower(String value) {
		return value == null ? "" : value.toLowerCase(Locale.ROOT);
	}

	private void broadcast(Clan clan, String path, Map<String, String> placeholders, UUID... excluded) {
		for (UUID memberId : clan.getMembers().keySet()) {
			boolean skip = false;
			for (UUID excludedId : excluded) {
				if (memberId.equals(excludedId)) {
					skip = true;
					break;
				}
			}
			if (skip)
				continue;
			Player online = Bukkit.getPlayer(memberId);
			if (online != null)
				send(online, path, placeholders);
		}
	}

	private void sendError(CommandSender sender, String reason) {
		switch (reason) {
		case "clan-not-found":
			send(sender, "clans.general.clan-not-found");
			break;
		case "target-clan-not-found":
			send(sender, "clans.general.clan-not-found");
			break;
		case "name-taken":
			send(sender, "clans.general.name-taken");
			break;
		case "not-member":
			send(sender, "clans.members.not-member");
			break;
		case "target-already-in-clan":
			send(sender, "clans.admin.errors.target-already-in-clan");
			break;
		case "already-allied":
			send(sender, "clans.relations.already-allied");
			break;
		case "cannot-ally-self":
			send(sender, "clans.relations.self-alliance");
			break;
		case "not-allied":
			send(sender, "clans.relations.no-alliance");
			break;
		case "invalid-rank":
			send(sender, "clans.errors.invalid-rank");
			break;
		case "leader-rank-required":
			send(sender, "clans.admin.errors.leader-rank-required");
			break;
		case "cannot-kick-leader":
			send(sender, "clans.admin.errors.cannot-kick-leader");
			break;
		case "clan-loading":
			send(sender, "clans.errors.clan-loading");
			break;
		case "invalid-number":
			send(sender, "general.invalid-number", map("value", ""));
			break;
		case "invalid-stat":
			send(sender, "clans.admin.errors.invalid-stat", map("stat", ""));
			break;
		case "invalid-member-capacity":
		case "member-capacity-below-current":
			send(sender, "clans.admin.errors.member-capacity-invalid");
			break;
		default:
			send(sender, "clans.errors.invalid-state");
			break;
		}
	}

	private String rootMessage(Throwable error) {
		Throwable cause = error;
		while (cause.getCause() != null)
			cause = cause.getCause();
		return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
	}

	private void send(CommandSender sender, String path) {
		sender.sendMessage(messages.get(path));
	}

	private void send(CommandSender sender, String path, Map<String, String> values) {
		sender.sendMessage(messages.get(path, values));
	}

	private Map<String, String> map(Object... values) {
		Map<String, String> result = new HashMap<>();
		for (int i = 0; i + 1 < values.length; i += 2)
			result.put(String.valueOf(values[i]), String.valueOf(values[i + 1]));
		return result;
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		int count = context.getArgumentCount();
		String sub = count > 0 ? lower(context.getArgument(0)) : "";
		if (count == 1)
			return Arrays.asList("help", "delete", "rename", "tag", "add", "kick", "setrank", "ally", "break", "pvp",
					"statistics", "stats", "reset", "slots");
		if (count == 2 && "help".equals(sub))
			return Arrays.asList("1", "2", "3");
		if (count == 2 && "break".equals(sub))
			return Collections.singletonList("ally");
		if (count == 2 && Arrays.asList("delete", "rename", "tag", "add", "kick", "setrank", "ally", "pvp",
				"statistics", "stats", "reset").contains(sub))
			return clanNames();
		if (count == 3 && "break".equals(sub) && "ally".equalsIgnoreCase(context.getArgument(1)))
			return clanNames();
		if (count == 3 && ("kick".equals(sub) || "setrank".equals(sub)))
			return memberNames(context.getArgument(1));
		if (count == 2 && "slots".equals(sub))
			return clanNames();
		if (count == 3 && "tag".equals(sub))
			return Collections.singletonList("clear");
		if (count == 3 && "add".equals(sub)) {
			List<String> names = new ArrayList<>();
			for (Player player : Bukkit.getOnlinePlayers())
				names.add(player.getName());
			return names;
		}
		if (count == 3 && "ally".equals(sub))
			return clanNames();
		if (count == 3 && ("statistics".equals(sub) || "stats".equals(sub)))
			return EDITABLE_STATS;
		if (count == 3 && "reset".equals(sub))
			return EDITABLE_STATS;
		if (count == 3 && "slots".equals(sub))
			return Arrays.asList("add", "remove", "set");
		if (count == 4 && "setrank".equals(sub))
			return new ArrayList<>(ranks.getRanks().keySet());
		if (count == 4 && ("statistics".equals(sub) || "stats".equals(sub)))
			return Arrays.asList("set", "add", "remove");
		if (count == 4 && "break".equals(sub) && "ally".equalsIgnoreCase(context.getArgument(1)))
			return clanNames();
		return Collections.emptyList();
	}

	private List<String> clanNames() {
		List<String> names = new ArrayList<>();
		for (Clan clan : clans.getAllClans())
			names.add(clan.getName());
		return names;
	}

	private List<String> memberNames(String clanName) {
		Clan clan = clans.getClanByName(clanName).orElse(null);
		if (clan == null)
			return Collections.emptyList();
		List<String> names = new ArrayList<>();
		for (ClanMember member : clan.getMembers().values())
			names.add(member.getName());
		return names;
	}
}
