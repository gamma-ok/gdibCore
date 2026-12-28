package me.gdib.core.modules.clans.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import java.text.SimpleDateFormat;
import java.util.Date;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;

import me.gdib.core.common.command.CommandContext;
import me.gdib.core.common.config.CoreConfig;
import me.gdib.core.common.command.CommandResult;
import me.gdib.core.common.command.CoreCommand;
import me.gdib.core.common.message.MessageManager;
import me.gdib.core.common.message.InteractiveMessageService;
import me.gdib.core.economy.EconomyService;
import me.gdib.core.economy.EconomyResult;
import me.gdib.core.modules.clans.config.ClanRanksConfig;
import me.gdib.core.modules.clans.config.ClansConfig;
import me.gdib.core.modules.clans.model.Clan;
import me.gdib.core.modules.clans.model.ClanInvitation;
import me.gdib.core.modules.clans.model.ClanMember;
import me.gdib.core.modules.clans.model.ClanPermission;
import me.gdib.core.modules.clans.model.ClanRank;
import me.gdib.core.modules.clans.service.ClanService;
import me.gdib.core.modules.statistics.service.StatsService;

/** User-facing clan identity, invitation and member-management commands. */
public final class ClanCommand implements CoreCommand {
	private static final String PERMISSION = "gdib.command.clan";

	private final ClanService clans;
	private final EconomyService economy;
	private final ClansConfig config;
	private final CoreConfig coreConfig;
	private final ClanRanksConfig ranks;
	private final MessageManager messages;
	private final me.gdib.core.modules.clans.listener.ClanChatListener chatListener;
	private final Supplier<StatsService> playerStatsSupplier;
	private final me.gdib.core.modules.clans.service.ClanRallyService rallyService;
	private final Map<UUID, Long> pendingDisbandConfirmations = new HashMap<>();
	private final Map<UUID, PendingLeaderConfirmation> pendingLeaderConfirmations = new HashMap<>();

	private static final class PendingLeaderConfirmation {
		private final UUID targetId;
		private final long expiresAt;

		private PendingLeaderConfirmation(UUID targetId, long expiresAt) {
			this.targetId = targetId;
			this.expiresAt = expiresAt;
		}
	}

	public ClanCommand(ClanService clans, EconomyService economy, ClansConfig config, CoreConfig coreConfig,
			ClanRanksConfig ranks, MessageManager messages,
			me.gdib.core.modules.clans.listener.ClanChatListener chatListener,
			Supplier<StatsService> playerStatsSupplier,
			me.gdib.core.modules.clans.service.ClanRallyService rallyService) {
		this.clans = clans;
		this.economy = economy;
		this.config = config;
		this.coreConfig = coreConfig;
		this.ranks = ranks;
		this.messages = messages;
		this.chatListener = chatListener;
		this.playerStatsSupplier = playerStatsSupplier;
		this.rallyService = rallyService;
	}

	@Override
	public String getName() {
		return "clan";
	}

	@Override
	public String getDescription() {
		return "Manage your clan, members, alliances and chat.";
	}

	@Override
	public String getUsage() {
		return "§cUsage: /clan <create|rename|tag|disband|invite|accept|leave|ally|chat|pvp|info|stats|top|list|help>";
	}

	@Override
	public CommandResult execute(CommandContext context) {
		CommandSender sender = context.getSender();
		if (!(sender instanceof Player)) {
			sender.sendMessage(messages.get("general.player-only"));
			return CommandResult.SUCCESS;
		}
		if (!sender.hasPermission(PERMISSION))
			return CommandResult.NO_PERMISSION;
		Player player = (Player) sender;
		if (!clans.isReady()) {
			send(player, "clans.errors.clan-loading");
			return CommandResult.SUCCESS;
		}
		if (context.getArgumentCount() == 0)
			return help(player, context);
		String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
		String expectedUsage = expectedUsage(sub, context);
		if (expectedUsage != null) {
			send(player, "general.command-usage", map("usage", expectedUsage));
			return CommandResult.SUCCESS;
		}
		try {
			switch (sub) {
			case "create":
				return create(player, context);
			case "rename":
				return rename(player, context);
			case "tag":
				return tag(player, context);
			case "invite":
				return invite(player, context);
			case "uninvite":
				return uninvite(player, context);
			case "accept":
			case "join":
				return accept(player, context);
			case "leave":
				return leave(player, context);
			case "disband":
				return disband(player, context);
			case "kick":
				return kick(player, context);
			case "promote":
				return changeRank(player, context, true);
			case "demote":
				return changeRank(player, context, false);
			case "setleader":
				return setLeader(player, context);
			case "ally":
				return ally(player, context);
			case "deny":
				return deny(player, context);
			case "unally":
				return cancelAlliance(player, context);
			case "break":
				return breakAllianceCommand(player, context);
			case "chat":
				return chatCommand(player, context);
			case "pvp":
			case "ff":
				return pvpToggle(player, context);
			case "rally":
				return rally(player, context);
			case "info":
			case "information":
			case "who":
			case "show":
				return info(player, context);
			case "stats":
			case "statistics":
				return statistics(player, context);
			case "top":
			case "leaderboard":
			case "lb":
				return top(player, context);
			case "list":
				return list(player, context);
			case "help":
				return help(player, context);
			default:
				return helpFirstPage(player);
			}
		} catch (IllegalStateException exception) {
			sendError(player, exception.getMessage());
			return CommandResult.SUCCESS;
		} catch (IllegalArgumentException exception) {
			send(player, "clans.general.invalid-name");
			return CommandResult.SUCCESS;
		}
	}

	private CommandResult create(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		String name = c.getArgument(1);
		if (!clans.isNameValid(name, config.getNameMinLength(), config.getNameMaxLength())) {
			send(player, "clans.general.invalid-name");
			send(player, "clans.general.invalid-length",
					map("min", config.getNameMinLength(), "max", config.getNameMaxLength()));
			return CommandResult.SUCCESS;
		}
		double cost = config.getCreateCost();
		if (cost <= 0.0) {
			complete(player, clans.createClan(player.getUniqueId(), player.getName(), name),
					() -> send(player, "clans.create.success", map("name", name)));
			return CommandResult.SUCCESS;
		}
		if (economy == null || !economy.isAvailable()) {
			send(player, "clans.create.economy-unavailable");
			return CommandResult.SUCCESS;
		}
		if (!economy.hasAccount(player.getUniqueId()) && !economy.createAccount(player.getUniqueId())) {
			send(player, "economy.account-not-found", map("player", player.getName()));
			return CommandResult.SUCCESS;
		}
		EconomyResult withdrawal = economy.withdraw(player.getUniqueId(), cost);
		if (!withdrawal.isSuccess()) {
			switch (withdrawal.getStatus()) {
			case INSUFFICIENT_FUNDS:
				send(player, "clans.create.insufficient-funds", map("cost", economy.format(cost)));
				break;
			case UNAVAILABLE:
				send(player, "clans.create.economy-unavailable");
				break;
			case ACCOUNT_NOT_FOUND:
				send(player, "economy.account-not-found", map("player", player.getName()));
				break;
			default:
				send(player, "economy.transaction-failed");
				break;
			}
			return CommandResult.SUCCESS;
		}
		CompletableFuture<Void> creation;
		try {
			creation = clans.createClan(player.getUniqueId(), player.getName(), name);
		} catch (RuntimeException exception) {
			refundClanCreation(player, cost, exception, player);
			return CommandResult.SUCCESS;
		}
		creation.whenComplete((ignored, error) -> Bukkit.getScheduler()
				.runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
					if (error == null) {
						if (player.isOnline()) {
							send(player, "clans.create.success", map("name", name));
							send(player, "clans.create.cost-charged", map("cost", economy.format(cost)));
						}
						return;
					}
					refundClanCreation(player, cost, error, player);
				}));
		return CommandResult.SUCCESS;
	}

	private CommandResult rename(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.RENAME);
		String name = c.getArgument(1);
		if (!clans.isNameValid(name, config.getNameMinLength(), config.getNameMaxLength())) {
			send(player, "clans.general.invalid-name");
			send(player, "clans.general.invalid-length",
					map("min", config.getNameMinLength(), "max", config.getNameMaxLength()));
			return CommandResult.SUCCESS;
		}
		complete(player, clans.renameClan(clan.getUniqueId(), name),
				() -> send(player, "clans.rename.success", map("name", name)));
		return CommandResult.SUCCESS;
	}

	private CommandResult tag(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.TAG);
		String tag = c.getArgument(1);
		if (tag.equalsIgnoreCase("clear")) {
			complete(player, clans.setTag(clan.getUniqueId(), null), () -> send(player, "clans.tag.cleared"));
			return CommandResult.SUCCESS;
		}
		if (!clans.isTagValid(tag, config.getTagMinLength(), config.getTagMaxLength(), config.getDeniedTagColors())) {
			send(player, "clans.tag.invalid", map("min", config.getTagMinLength(), "max", config.getTagMaxLength()));
			for (String denied : config.getDeniedTagColors())
				if (tag.toLowerCase(Locale.ROOT).contains(denied)) {
					send(player, "clans.tag.denied-color", map("code", denied));
					break;
				}
			return CommandResult.SUCCESS;
		}
		complete(player, clans.setTag(clan.getUniqueId(), tag),
				() -> send(player, "clans.tag.success", map("tag", tag)));
		return CommandResult.SUCCESS;
	}

	private CommandResult invite(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.INVITE);
		Player onlineTarget = Bukkit.getPlayerExact(c.getArgument(1));
		UUID targetId;
		String targetName;
		if (onlineTarget != null) {
			targetId = onlineTarget.getUniqueId();
			targetName = onlineTarget.getName();
		} else {
			send(player, "general.player-not-found", map("player", c.getArgument(1)));
			return CommandResult.SUCCESS;
		}
		if (targetId.equals(player.getUniqueId())) {
			send(player, "clans.errors.cannot-target-self");
			return CommandResult.SUCCESS;
		}
		Clan targetClan = clans.getClanByMember(targetId).orElse(null);
		if (targetClan != null) {
			String path = targetClan.getUniqueId().equals(clan.getUniqueId()) ? "clans.general.target-already-member"
					: "clans.general.target-already-in-clan";
			send(player, path, map("player", targetName));
			return CommandResult.SUCCESS;
		}
		if (clan.getMemberCount() >= clan.getMaxMembers(config.getDefaultMaxMembers())) {
			send(player, "clans.members.full");
			return CommandResult.SUCCESS;
		}
		final String inviteeName = targetName;
		CompletableFuture<Void> invitationWrite = clans.invite(clan.getUniqueId(), player.getUniqueId(),
				player.getName(), targetId, inviteeName, config.getInvitationTimeoutSeconds());
		invitationWrite.whenComplete((ignored, error) -> {
			if (error != null)
				return;
			Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
				Clan updated = clans.getClan(clan.getUniqueId()).orElse(null);
				ClanInvitation invitation = updated == null ? null : updated.getPendingInvitation(targetId);
				if (invitation != null)
					scheduleInvitationExpiration(invitation);
			});
		});
		complete(player, invitationWrite, () -> {
			send(player, "clans.invitations.sent", map("player", inviteeName));
			if (onlineTarget != null)
				sendRequestMessage(onlineTarget, "clans.invitations.received", map("clan", clan.getName()),
						"/clan accept " + clan.getName(), "/clan deny " + clan.getName() + " invitation");
		});
		return CommandResult.SUCCESS;
	}

	private CommandResult uninvite(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.UNINVITE);
		ClanInvitation pending = clans.findPendingInvitation(clan.getUniqueId(), c.getArgument(1)).orElse(null);
		if (pending == null) {
			send(player, "clans.invitations.no-pending");
			return CommandResult.SUCCESS;
		}
		UUID targetId = pending.getInviteeId();
		final String targetName = pending.getInviteeName();
		complete(player, clans.cancelInvitation(clan.getUniqueId(), targetId),
				() -> send(player, "clans.invitations.cancelled", map("player", targetName)));
		return CommandResult.SUCCESS;
	}

	private CommandResult accept(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		String clanName = c.getArgument(1);
		complete(player,
				clans.acceptInvitation(player.getUniqueId(), player.getName(), clanName, config.getDefaultMaxMembers()),
				() -> {
					Clan joined = clans.getClanByMember(player.getUniqueId()).orElse(null);
					send(player, "clans.invitations.accepted-self",
							map("clan", joined == null ? clanName : joined.getName()));
					if (joined != null)
						broadcast(joined, "clans.members.joined", map("player", player.getName()),
								player.getUniqueId());
				});
		return CommandResult.SUCCESS;
	}

	private CommandResult disband(Player player, CommandContext c) {
		Clan clan = requireClan(player);
		if (!clan.getLeaderId().equals(player.getUniqueId())) {
			send(player, "general.no-permission");
			return CommandResult.SUCCESS;
		}
		long now = System.currentTimeMillis();
		Long expiresAt = pendingDisbandConfirmations.get(player.getUniqueId());
		if (expiresAt == null) {
			startDisbandConfirmation(player);
			return CommandResult.SUCCESS;
		}
		if (now >= expiresAt.longValue()) {
			// Fallback for the narrow race where the command is processed at the
			// deadline before the scheduled expiry callback. The callback removes
			// this entry first in the normal case, so this cannot duplicate it.
			pendingDisbandConfirmations.remove(player.getUniqueId());
			send(player, "general.confirmation-expired");
			startDisbandConfirmation(player);
			return CommandResult.SUCCESS;
		}
		pendingDisbandConfirmations.remove(player.getUniqueId());
		complete(player, clans.disband(player.getUniqueId()), () -> send(player, "clans.disband.success"));
		return CommandResult.SUCCESS;
	}

	private void startDisbandConfirmation(final Player player) {
		final UUID confirmer = player.getUniqueId();
		final long deadline = System.currentTimeMillis() + coreConfig.getConfirmationTimeoutSeconds() * 1000L;
		pendingDisbandConfirmations.put(confirmer, deadline);
		scheduleDisbandExpiration(confirmer, deadline);
		send(player, "general.confirmation-required",
				map("seconds", coreConfig.getConfirmationTimeoutSeconds(), "action", "/clan disband"));
	}

	private void scheduleDisbandExpiration(final UUID confirmer, final long deadline) {
		long remainingMillis = Math.max(1L, deadline - System.currentTimeMillis());
		long delayTicks = Math.max(1L, (remainingMillis + 49L) / 50L);
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
			Long current = pendingDisbandConfirmations.get(confirmer);
			if (current == null || current.longValue() != deadline)
				return;
			if (System.currentTimeMillis() < deadline) {
				// Bukkit schedules in ticks; a callback can run a few milliseconds
				// before the wall-clock deadline. Recheck instead of losing expiry.
				scheduleDisbandExpiration(confirmer, deadline);
				return;
			}
			pendingDisbandConfirmations.remove(confirmer);
			Player online = Bukkit.getPlayer(confirmer);
			if (online != null)
				send(online, "general.confirmation-expired");
		}, delayTicks);
	}

	public void schedulePendingInvitationExpirations() {
		for (Clan clan : clans.getAllClans()) {
			for (ClanInvitation invitation : clan.getInvitations()) {
				if (invitation.getStatus() == ClanInvitation.Status.PENDING)
					scheduleInvitationExpiration(invitation);
			}
		}
	}

	private void scheduleInvitationExpiration(final ClanInvitation invitation) {
		long delayMillis = Math.max(0L, invitation.getExpiresAt() - System.currentTimeMillis());
		long delayTicks = Math.max(1L, (delayMillis + 49L) / 50L);
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
			if (!clans.isReady())
				return;
			try {
				clans.expireInvitation(invitation.getClanId(), invitation.getId()).whenComplete((expired, error) -> {
					if (error != null || !Boolean.TRUE.equals(expired))
						return;
					Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
						Player invitee = Bukkit.getPlayer(invitation.getInviteeId());
						if (invitee != null)
							send(invitee, "clans.invitations.expired");
						Player inviter = Bukkit.getPlayer(invitation.getInviterId());
						if (inviter != null)
							send(inviter, "clans.invitations.expired-notice",
									map("player", invitation.getInviteeName()));
					});
				}).exceptionally(error -> {
					if (clans.getClan(invitation.getClanId()).isPresent())
						scheduleInvitationExpirationRetry(invitation);
					return null;
				});
			} catch (IllegalStateException ignored) {
				// Retry only while the clan still exists; an accepted or disbanded invitation
				// needs no timer.
				if (clans.getClan(invitation.getClanId()).isPresent())
					scheduleInvitationExpirationRetry(invitation);
			}
		}, delayTicks);
	}

	private void scheduleInvitationExpirationRetry(final ClanInvitation invitation) {
		Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"),
				() -> scheduleInvitationExpiration(invitation), 20L);
	}

	private CommandResult leave(Player player, CommandContext c) {
		if (c.getArgumentCount() != 1)
			return help(player, c);
		Clan clan = requireClan(player);
		double contribution = clan.getMember(player.getUniqueId()).getContributedPoints();
		complete(player, clans.leave(player.getUniqueId(), config.isRemoveContributedPointsOnLeave()), () -> {
			send(player, "clans.members.left", map("clan", clan.getName()));
			broadcast(clan, "clans.members.left-broadcast", map("player", player.getName()), player.getUniqueId());
			if (config.isRemoveContributedPointsOnLeave() && contribution != 0.0)
				broadcast(clan, "clans.members.contribution-removed",
						map("points", String.format(Locale.US, "%.2f", contribution), "player", player.getName()),
						player.getUniqueId());
		});
		return CommandResult.SUCCESS;
	}

	private CommandResult kick(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.KICK);
		ClanMember target = findMember(clan, c.getArgument(1));
		if (target == null) {
			send(player, "clans.members.not-member");
			return CommandResult.SUCCESS;
		}
		if (player.getUniqueId().equals(target.getUniqueId())) {
			send(player, "clans.errors.cannot-target-self");
			return CommandResult.SUCCESS;
		}
		if (!clans.canTarget(player.getUniqueId(), target.getUniqueId())) {
			send(player, "clans.errors.cannot-target-higher-rank");
			return CommandResult.SUCCESS;
		}
		double contribution = target.getContributedPoints();
		complete(player,
				clans.kick(player.getUniqueId(), target.getUniqueId(), config.isRemoveContributedPointsOnLeave()),
				() -> {
					Player online = Bukkit.getPlayer(target.getUniqueId());
					if (online != null)
						send(online, "clans.members.kicked", map("clan", clan.getName(), "player", player.getName()));
					send(player, "clans.members.kicked-by", map("member", target.getName()));
					broadcast(clan, "clans.members.kicked-broadcast",
							map("member", target.getName(), "player", player.getName()), target.getUniqueId(),
							player.getUniqueId());
					if (config.isRemoveContributedPointsOnLeave() && contribution != 0.0)
						broadcast(
								clan, "clans.members.contribution-removed", map("points",
										String.format(Locale.US, "%.2f", contribution), "player", target.getName()),
								target.getUniqueId());
				});
		return CommandResult.SUCCESS;
	}

	private CommandResult changeRank(Player player, CommandContext c, boolean promote) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan clan = requireClan(player);
		ClanMember target = findMember(clan, c.getArgument(1));
		if (target == null) {
			send(player, "clans.members.not-member");
			return CommandResult.SUCCESS;
		}
		ClanPermission permission = promote ? ClanPermission.PROMOTE : ClanPermission.DEMOTE;
		requirePermission(player, permission);
		if (!clans.canTarget(player.getUniqueId(), target.getUniqueId())) {
			send(player, "clans.errors.cannot-target-higher-rank");
			return CommandResult.SUCCESS;
		}
		complete(player, clans.changeRank(player.getUniqueId(), target.getUniqueId(), promote), () -> {
			Clan updated = clans.getClan(clan.getUniqueId()).orElse(clan);
			ClanMember updatedMember = updated.getMember(target.getUniqueId());
			ClanRank rank = ranks.getRank(updatedMember.getRankId());
			send(player, promote ? "clans.ranks.promoted" : "clans.ranks.demoted",
					map("player", target.getName(), "rank", messages.format(rank.getDisplayName())));
		});
		return CommandResult.SUCCESS;
	}

	private CommandResult setLeader(Player player, CommandContext c) {
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.SET_LEADER);
		ClanMember target = findMember(clan, c.getArgument(1));
		if (target == null) {
			send(player, "clans.members.not-member");
			return CommandResult.SUCCESS;
		}
		if (target.getUniqueId().equals(player.getUniqueId())) {
			send(player, "clans.errors.cannot-target-self");
			return CommandResult.SUCCESS;
		}
		long now = System.currentTimeMillis();
		PendingLeaderConfirmation pending = pendingLeaderConfirmations.get(player.getUniqueId());
		if (pending == null || !pending.targetId.equals(target.getUniqueId()) || now >= pending.expiresAt) {
			if (pending != null && now >= pending.expiresAt)
				send(player, "general.confirmation-expired");
			final UUID actorId = player.getUniqueId();
			final UUID targetId = target.getUniqueId();
			final long deadline = now + coreConfig.getConfirmationTimeoutSeconds() * 1000L;
			PendingLeaderConfirmation confirmation = new PendingLeaderConfirmation(targetId, deadline);
			pendingLeaderConfirmations.put(actorId, confirmation);
			Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
				if (pendingLeaderConfirmations.get(actorId) == confirmation && System.currentTimeMillis() >= deadline) {
					pendingLeaderConfirmations.remove(actorId);
					Player online = Bukkit.getPlayer(actorId);
					if (online != null)
						send(online, "general.confirmation-expired");
				}
			}, coreConfig.getConfirmationTimeoutSeconds() * 20L);
			send(player, "general.confirmation-required", map("seconds", coreConfig.getConfirmationTimeoutSeconds(),
					"action", "/clan setleader " + target.getName()));
			return CommandResult.SUCCESS;
		}
		pendingLeaderConfirmations.remove(player.getUniqueId());
		complete(player, clans.transferLeader(player.getUniqueId(), target.getUniqueId()), () -> {
			send(player, "clans.ranks.leader-transferred", map("player", target.getName()));
			Player online = Bukkit.getPlayer(target.getUniqueId());
			if (online != null)
				send(online, "clans.ranks.leader-transferred", map("player", target.getName()));
		});
		return CommandResult.SUCCESS;
	}

	private CommandResult ally(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan source = requireClan(player);
		requirePermission(player, ClanPermission.ALLY);
		Clan target = resolveClan(c.getArgument(1));
		if (target == null) {
			send(player, "clans.general.clan-not-found");
			return CommandResult.SUCCESS;
		}
		if (target.getUniqueId().equals(source.getUniqueId())) {
			send(player, "clans.relations.self-alliance");
			return CommandResult.SUCCESS;
		}
		if (source.getAllies().contains(target.getUniqueId())) {
			send(player, "clans.relations.already-allied");
			return CommandResult.SUCCESS;
		}
		if (target.getOutgoingAllianceRequests().contains(source.getUniqueId())) {
			complete(player, clans.acceptAlliance(player.getUniqueId(), target.getName(), config.getDefaultMaxAllies()),
					() -> {
						notifyClan(source, "clans.relations.ally-accepted", map("clan", target.getName()));
						notifyClan(target, "clans.relations.ally-accepted-notice", map("clan", source.getName()));
					});
			return CommandResult.SUCCESS;
		}
		complete(player, clans.requestAlliance(player.getUniqueId(), target.getName(), config.getDefaultMaxAllies()),
				() -> {
					send(player, "clans.relations.ally-requested", map("clan", target.getName()));
					notifyClanRequest(target, "clans.relations.ally-request-received", map("clan", source.getName()),
						"/clan ally " + source.getName(), "/clan deny " + source.getName() + " alliance");
				});
		return CommandResult.SUCCESS;
	}

	private CommandResult deny(Player player, CommandContext c) {
		if (c.getArgumentCount() < 1 || c.getArgumentCount() > 3)
			return help(player, c);
		String requestedClan = c.getArgumentCount() >= 2 ? c.getArgument(1) : null;
		String requestedType = c.getArgumentCount() == 3 ? c.getArgument(2).toLowerCase(Locale.ROOT) : null;
		if (requestedType != null && !requestedType.equals("invitation") && !requestedType.equals("alliance"))
			return help(player, c);

		PendingRequestChoice latest = null;
		long now = System.currentTimeMillis();

		for (Clan source : clans.getAllClans()) {
			for (ClanInvitation invitation : source.getInvitations()) {
				if ((requestedType == null || requestedType.equals("invitation"))
						&& (requestedClan == null || source.getName().equalsIgnoreCase(requestedClan))
						&& invitation.getInviteeId().equals(player.getUniqueId())
						&& invitation.getStatus() == ClanInvitation.Status.PENDING && invitation.getExpiresAt() > now
						&& (latest == null || invitation.getCreatedAt() > latest.createdAt)) {
					latest = new PendingRequestChoice(source, false, invitation.getCreatedAt());
				}
			}
		}

		Clan ownClan = clans.getClanByMember(player.getUniqueId()).orElse(null);
		if (ownClan != null) {
			for (Clan source : clans.getAllClans()) {
				if ((requestedType != null && !requestedType.equals("alliance"))
						|| (requestedClan != null && !source.getName().equalsIgnoreCase(requestedClan))
						|| !source.getOutgoingAllianceRequests().contains(ownClan.getUniqueId()))
					continue;
				long createdAt = source.getOutgoingAllianceRequestCreatedAt(ownClan.getUniqueId());
				if (latest == null || createdAt > latest.createdAt)
					latest = new PendingRequestChoice(source, true, createdAt);
			}
		}

		if (latest == null) {
			send(player, "clans.errors.no-pending-requests");
			return CommandResult.SUCCESS;
		}

		final Clan source = latest.source;
		if (latest.alliance) {
			complete(player, clans.denyAlliance(player.getUniqueId(), source.getName()), () -> {
				send(player, "clans.relations.ally-denied", map("clan", source.getName()));
				notifyClan(source, "clans.relations.ally-denied-notice", map("clan", ownClan.getName()));
			});
		} else {
			complete(player, clans.declineInvitation(player.getUniqueId(), source.getName()), declined -> {
				send(player, "clans.invitations.denied", map("clan", source.getName()));
				Player inviter = Bukkit.getPlayer(declined.getInviterId());
				if (inviter != null)
					send(inviter, "clans.invitations.denied-notice", map("player", player.getName()));
			});
		}
		return CommandResult.SUCCESS;
	}

	private static final class PendingRequestChoice {
		private final Clan source;
		private final boolean alliance;
		private final long createdAt;

		private PendingRequestChoice(Clan source, boolean alliance, long createdAt) {
			this.source = source;
			this.alliance = alliance;
			this.createdAt = createdAt;
		}
	}

	private CommandResult cancelAlliance(Player player, CommandContext c) {
		if (c.getArgumentCount() != 2)
			return help(player, c);
		Clan own = requireClan(player);
		requirePermission(player, ClanPermission.ALLY);
		Clan target = resolveClan(c.getArgument(1));
		if (target == null) {
			send(player, "clans.general.clan-not-found");
			return CommandResult.SUCCESS;
		}
		complete(player, clans.cancelAllianceRequest(player.getUniqueId(), target.getName()), () -> {
			send(player, "clans.relations.ally-cancelled", map("clan", target.getName()));
			notifyClan(target, "clans.relations.ally-cancelled-notice", map("clan", own.getName()));
		});
		return CommandResult.SUCCESS;
	}

	private CommandResult breakAllianceCommand(Player player, CommandContext c) {
		if (c.getArgumentCount() != 3)
			return help(player, c);
		String targetArgument;
		if (c.getArgument(0).equalsIgnoreCase("break") && c.getArgument(1).equalsIgnoreCase("ally"))
			targetArgument = c.getArgument(2);
		else
			return help(player, c);
		Clan own = requireClan(player);
		requirePermission(player, ClanPermission.BREAKALLY);
		Clan target = resolveClan(targetArgument);
		if (target == null) {
			send(player, "clans.general.clan-not-found");
			return CommandResult.SUCCESS;
		}
		complete(player, clans.breakAlliance(player.getUniqueId(), target.getName()), () -> {
			send(player, "clans.relations.ally-removed", map("clan", target.getName()));
			notifyClan(target, "clans.relations.ally-removed-notice", map("clan", own.getName()));
			chatListener.onAlliesChanged(clans.getClan(own.getUniqueId()).orElse(own));
			chatListener.onAlliesChanged(clans.getClan(target.getUniqueId()).orElse(target));
		});
		return CommandResult.SUCCESS;
	}

	private Clan resolveClan(String name) {
		Clan target = clans.getClanByName(name).orElse(null);
		if (target != null)
			return target;
		Player online = Bukkit.getPlayerExact(name);
		if (online != null)
			return clans.getClanByMember(online.getUniqueId()).orElse(null);
		for (Clan candidate : clans.getAllClans())
			for (ClanMember member : candidate.getMembers().values())
				if (member.getName().equalsIgnoreCase(name))
					return candidate;
		return null;
	}

	private void notifyClan(Clan clan, String path, Map<String, String> values) {
		for (UUID id : clan.getMembers().keySet()) {
			Player online = Bukkit.getPlayer(id);
			if (online != null)
				send(online, path, values);
		}
	}

	private void notifyClanRequest(Clan clan, String path, Map<String, String> values, String acceptCommand,
			String denyCommand) {
		for (UUID id : clan.getMembers().keySet()) {
			Player online = Bukkit.getPlayer(id);
			if (online != null)
				sendRequestMessage(online, path, values, acceptCommand, denyCommand);
		}
	}

	private void sendRequestMessage(Player player, String path, Map<String, String> values, String acceptCommand,
			String denyCommand) {
		Map<String, InteractiveMessageService.Button> buttons = new HashMap<>();
		buttons.put("accept", new InteractiveMessageService.Button(config.getInvitationAcceptText(),
				config.getInvitationAcceptHover(), acceptCommand));
		buttons.put("deny", new InteractiveMessageService.Button(config.getInvitationDenyText(),
				config.getInvitationDenyHover(), denyCommand));
		InteractiveMessageService.sendTemplate(player, messages.get(path, values), buttons);
	}

	private CommandResult info(Player player, CommandContext c) {
		if (c.getArgumentCount() > 2)
			return help(player, c);
		Clan clan = c.getArgumentCount() == 1 ? clans.getClanByMember(player.getUniqueId()).orElse(null)
				: resolveClan(c.getArgument(1));
		if (clan == null) {
			send(player, c.getArgumentCount() == 1 ? "clans.general.no-clan" : "clans.general.clan-not-found");
			return CommandResult.SUCCESS;
		}

		Map<String, String> values = clanPlaceholders(clan);
		for (String line : messages.getList("clans.information.format")) {
			if (line.startsWith("{?") && line.contains("}")) {
				int close = line.indexOf('}');
				String section = line.substring(2, close);
				String content = line.substring(close + 1);
				if (hasInformationSection(clan, section)) {
					if ("coleaders".equals(section) || "captains".equals(section) || "members".equals(section))
						sendRankMembers(player, clan, section, content);
					else if ("allies".equals(section))
						player.sendMessage(messages.format(content, values));
					else
						player.sendMessage(messages.format(content, values));
				}
				continue;
			}
			if (line.contains("<leader>")) {
				sendLeaderLine(player, clan, line, values);
			} else {
				player.sendMessage(messages.format(line, values));
			}
		}
		return CommandResult.SUCCESS;
	}

	private void sendLeaderLine(Player viewer, Clan clan, String line, Map<String, String> values) {
		ClanMember leader = clan.getMember(clan.getLeaderId());
		if (leader == null) {
			viewer.sendMessage(messages.format(line, values));
			return;
		}
		int marker = line.indexOf("<leader>");
		String before = marker < 0 ? line : line.substring(0, marker);
		String after = marker < 0 ? "" : line.substring(marker + "<leader>".length());
		List<BaseComponent> components = new ArrayList<>();
		components.addAll(java.util.Arrays.asList(TextComponent.fromLegacyText(messages.format(before, values))));
		String display = memberDisplay(clan, leader.getUniqueId());
		BaseComponent[] nameParts = TextComponent.fromLegacyText(messages.format(display));
		if (config.isMemberTooltipEnabled()) {
			HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT,
					new ComponentBuilder(messages.format(buildMemberTooltip(leader))).create());
			for (BaseComponent part : nameParts)
				part.setHoverEvent(hover);
		}
		components.addAll(java.util.Arrays.asList(nameParts));
		components.addAll(java.util.Arrays.asList(TextComponent.fromLegacyText(messages.format(after, values))));
		viewer.spigot().sendMessage(components.toArray(new BaseComponent[0]));
	}

	private boolean hasInformationSection(Clan clan, String section) {
		if ("coleaders".equals(section))
			return !rankMembers(clan, "coleader").isEmpty();
		if ("captains".equals(section))
			return !rankMembers(clan, "captain").isEmpty();
		if ("members".equals(section))
			return !rankMembers(clan, "member").isEmpty();
		if ("allies".equals(section))
			return !clan.getAllies().isEmpty();
		if ("tag".equals(section))
			return clan.getTag() != null && !clan.getTag().isEmpty();
		return true;
	}

	private List<ClanMember> rankMembers(Clan clan, String rank) {
		String normalized = rank.toLowerCase(Locale.ROOT);
		if ("coleaders".equals(normalized))
			normalized = "coleader";
		else if ("captains".equals(normalized))
			normalized = "captain";
		else if ("members".equals(normalized))
			normalized = "member";
		List<ClanMember> result = new ArrayList<>();
		for (ClanMember member : clan.getMembers().values())
			if (normalized.equalsIgnoreCase(member.getRankId()))
				result.add(member);
		return result;
	}

	private void sendRankMembers(Player viewer, Clan clan, String rank, String lineFormat) {
		String placeholder = "<" + rank + ">";
		int placeholderIndex = lineFormat.indexOf(placeholder);
		String label = placeholderIndex >= 0 ? lineFormat.substring(0, placeholderIndex) : lineFormat;

		List<ClanMember> members = rankMembers(clan, rank);
		List<BaseComponent> output = new ArrayList<>();
		output.addAll(java.util.Arrays.asList(TextComponent.fromLegacyText(messages.format(label))));
		for (int i = 0; i < members.size(); i++) {
			if (i > 0)
				output.addAll(java.util.Arrays.asList(TextComponent.fromLegacyText(messages.format("&7, "))));
			ClanMember member = members.get(i);
			String display = memberDisplay(clan, member.getUniqueId());
			BaseComponent[] nameParts = TextComponent.fromLegacyText(messages.format(display));
			if (config.isMemberTooltipEnabled()) {
				HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT,
						new ComponentBuilder(messages.format(buildMemberTooltip(member))).create());
				for (BaseComponent part : nameParts)
					part.setHoverEvent(hover);
			}
			output.addAll(java.util.Arrays.asList(nameParts));
		}
		viewer.spigot().sendMessage(output.toArray(new BaseComponent[0]));
	}

	private String buildMemberTooltip(ClanMember member) {
		Map<String, String> values = new HashMap<>();
		values.put("kills", playerStat(member.getUniqueId(), "kills", String.valueOf(member.getKills())));
		values.put("deaths", playerStat(member.getUniqueId(), "deaths", "0"));
		values.put("kdr", playerStat(member.getUniqueId(), "kdr", values.get("kills")));
		values.put("killstreak", playerStat(member.getUniqueId(), "killstreak", "0"));
		values.put("best_killstreak",
				playerStat(member.getUniqueId(), "best_killstreak", String.valueOf(member.getBestKillstreak())));
		List<String> lines = messages.getList("clans.information.tooltip");
		StringBuilder tooltip = new StringBuilder();
		for (String line : lines) {
			if (tooltip.length() > 0)
				tooltip.append("\n");
			tooltip.append(replacePlaceholders(line, values));
		}
		return tooltip.toString();
	}

	private String playerStat(UUID id, String key, String fallback) {
		StatsService playerStats = playerStatsSupplier == null ? null : playerStatsSupplier.get();
		if (playerStats == null || !playerStats.isReady())
			return fallback;
		String value = playerStats.getPlaceholder(id, key);
		return value == null || value.isEmpty() ? fallback : value;
	}

	private String replacePlaceholders(String input, Map<String, String> values) {
		String result = input;
		for (Map.Entry<String, String> entry : values.entrySet())
			result = result.replace("<" + entry.getKey() + ">", entry.getValue());
		return result;
	}

	private CommandResult statistics(Player player, CommandContext c) {
		if (c.getArgumentCount() > 2)
			return help(player, c);
		Clan clan = c.getArgumentCount() == 1 ? clans.getClanByMember(player.getUniqueId()).orElse(null)
				: resolveClan(c.getArgument(1));
		if (clan == null) {
			send(player, c.getArgumentCount() == 1 ? "clans.general.no-clan" : "clans.general.clan-not-found");
			return CommandResult.SUCCESS;
		}
		Map<String, String> values = clanPlaceholders(clan);
		for (String line : messages.getList("clans.statistics.format"))
			player.sendMessage(messages.format(line, values));
		return CommandResult.SUCCESS;
	}

	private CommandResult top(Player player, CommandContext c) {
		if (c.getArgumentCount() > 2)
			return help(player, c);
		String type = c.getArgumentCount() == 2 ? c.getArgument(1).toLowerCase(Locale.ROOT) : "points";
		final String sort = type;
		if (!Arrays.asList("points", "kills", "deaths", "kdr", "koth-captures", "level", "best-killstreak")
				.contains(sort)) {
			send(player, "general.invalid-leaderboard-type",
					map("type", sort, "available", "points, kills, deaths, kdr, koth-captures, level, best-killstreak"));
			return CommandResult.SUCCESS;
		}
		List<Clan> ordered = new ArrayList<>(clans.getAllClans());
		Collections.sort(ordered, new Comparator<Clan>() {
			@Override
			public int compare(Clan a, Clan b) {
				return Double.compare(metric(b, sort), metric(a, sort));
			}
		});
		int limit = Math.min(10, ordered.size());
		for (String line : messages.getList("clans.leaderboard.format")) {
			if (line.equals("{entries}")) {
				if (limit == 0)
					send(player, "clans.leaderboard.empty");
				for (int i = 0; i < limit; i++) {
					Clan clan = ordered.get(i);
					send(player, "clans.leaderboard.entry",
							map("pos", i + 1, "clan", clan.getName(), "value", metricDisplay(clan, sort)));
				}
			} else
				player.sendMessage(messages.format(line, map("type", leaderboardTitle(sort))));
		}
		return CommandResult.SUCCESS;
	}

	private CommandResult list(Player player, CommandContext c) {
		if (c.getArgumentCount() > 2)
			return help(player, c);
		int page = 1;
		if (c.getArgumentCount() == 2) {
			try {
				page = Integer.parseInt(c.getArgument(1));
			} catch (NumberFormatException ex) {
				send(player, "clans.errors.page-out-of-range");
				return CommandResult.SUCCESS;
			}
		}
		List<Clan> ordered = new ArrayList<>(clans.getAllClans());
		Collections.sort(ordered, new Comparator<Clan>() {
			@Override
			public int compare(Clan a, Clan b) {
				return a.getName().compareToIgnoreCase(b.getName());
			}
		});
		int pageSize = 10;
		int max = Math.max(1, (ordered.size() + pageSize - 1) / pageSize);
		if (page < 1 || page > max) {
			send(player, "clans.errors.page-out-of-range");
			return CommandResult.SUCCESS;
		}
		int start = (page - 1) * pageSize;
		for (String line : messages.getList("clans.list.format")) {
			if (line.equals("{entries}")) {
				if (ordered.isEmpty())
					send(player, "clans.list.empty");
				for (int i = start; i < Math.min(start + pageSize, ordered.size()); i++) {
					Clan clan = ordered.get(i);
					int online = 0;
					for (UUID id : clan.getMembers().keySet())
						if (Bukkit.getPlayer(id) != null)
							online++;
					send(player, "clans.list.entry", map("pos", i + 1, "clan", clan.getName(), "online", online,
							"total", clan.getMemberCount()));
				}
			} else if (line.contains("<max>")) {
				player.sendMessage(messages.format(line, map("page", page, "max", max)));
			} else {
				player.sendMessage(messages.format(line));
			}
		}
		return CommandResult.SUCCESS;
	}

	private String expectedUsage(String sub, CommandContext c) {
		int count = c.getArgumentCount();
		String usage = null;
		if (Arrays.asList("create", "rename", "invite", "uninvite", "accept", "join", "kick", "promote", "demote",
				"setleader", "ally", "unally").contains(sub)) {
			usage = "/clan " + sub + " <" + (Arrays.asList("create", "rename").contains(sub) ? "name"
					: Arrays.asList("invite", "uninvite", "kick", "promote", "demote", "setleader").contains(sub)
							? "player"
							: "clan|player")
					+ ">";
			if (count != 2)
				return usage;
		}
		if ("deny".equals(sub))
			return count >= 1 && count <= 3 ? null : "/clan deny [clan] [invitation|alliance]";
		if ("break".equals(sub))
			return count == 3 && "ally".equalsIgnoreCase(c.getArgument(1)) ? null : "/clan break ally <clan|player>";
		if ("tag".equals(sub))
			return count == 2 ? null : "/clan tag <tag|clear>";
		if ("disband".equals(sub) || "leave".equals(sub) || "rally".equals(sub) || "pvp".equals(sub)
				|| "ff".equals(sub))
			return count == 1 ? null : "/clan " + sub;
		if ("chat".equals(sub))
			return count == 1 || (count == 2 && "ally".equalsIgnoreCase(c.getArgument(1))) ? null : "/clan chat [ally]";
		if (Arrays.asList("info", "information", "who", "show", "stats", "statistics", "top", "leaderboard", "lb",
				"list", "help").contains(sub))
			return count <= 2 ? null : "/clan " + sub + " [argument]";
		return null;
	}

	private CommandResult helpFirstPage(Player player) {
		for (String line : messages.getList("clans.help-1"))
			player.sendMessage(messages.format(line));
		return CommandResult.SUCCESS;
	}

	private CommandResult help(Player player, CommandContext c) {
		int page = 1;
		if (c.getArgumentCount() == 2) {
			try {
				page = Integer.parseInt(c.getArgument(1));
			} catch (NumberFormatException ex) {
				send(player, "clans.errors.page-out-of-range");
				return CommandResult.SUCCESS;
			}
		}
		int maxPage = messages.getSequentialPageCount("clans", "help-");
		if (page < 1 || page > maxPage) {
			send(player, "clans.errors.page-out-of-range");
			return CommandResult.SUCCESS;
		}
		List<String> lines = messages.getList("clans.help-" + page);
		for (String line : lines)
			player.sendMessage(messages.format(line));
		return CommandResult.SUCCESS;
	}

	private Map<String, String> clanPlaceholders(Clan clan) {
		Map<String, String> values = map("clan", clan.getName(), "online", onlineCount(clan), "total",
				clan.getMemberCount(), "date", new SimpleDateFormat("MM/dd/yyyy").format(new Date(clan.getCreatedAt())),
				"leader", memberDisplay(clan, clan.getLeaderId()), "points",
				String.format(Locale.US, "%.2f", clan.getPoints()), "position", clanPosition(clan), "pvp",
				messages.get(clan.isPvpEnabled() ? "status.enabled" : "status.disabled"), "kills", clan.getKills(),
				"deaths", clan.getDeaths(), "kdr", ratio(clan.getKills(), clan.getDeaths()), "koth-captures",
				clan.getKothCaptures(), "level", clan.getLevel(), "xp", clan.getLevelXp(), "level_xp",
				clan.getLevelXp(), "level_xp_required", clanXpRequired(clan), "next_level", clan.getLevel() + 1,
				"level_progress", clanProgressPercent(clan), "level_progress_bar", clanProgressBar(clan), "xp_to_next",
				Math.max(0L, clanXpRequired(clan) - clan.getLevelXp()), "tag",
				clan.getTag() == null ? "" : clan.getTag(), "coleaders", rankNames(clan, "coleader"), "captains",
				rankNames(clan, "captain"), "members", rankNames(clan, "member"), "allies", allyNames(clan),
				"best_killstreak", bestStreak(clan), "killstreak_value", bestStreak(clan), "killstreak_player",
				bestStreakPlayer(clan));
		return values;
	}

	private int onlineCount(Clan clan) {
		int count = 0;
		for (UUID id : clan.getMembers().keySet())
			if (Bukkit.getPlayer(id) != null)
				count++;
		return count;
	}

	private String memberDisplay(Clan clan, UUID id) {
		ClanMember m = clan.getMember(id);
		if (m == null)
			return "Unknown";
		Player online = Bukkit.getPlayer(id);
		String color = online != null ? "&a" : "&7";
		String display = color + m.getName();
		if (config.isShowMemberClanKills())
			display += config.getMemberKillsFormat().replace("<kills>", String.valueOf(m.getKills()));
		return display;
	}

	private String rankNames(Clan clan, String rank) {
		List<String> names = new ArrayList<>();
		for (ClanMember m : clan.getMembers().values())
			if (rank.equalsIgnoreCase(m.getRankId()))
				names.add(memberDisplay(clan, m.getUniqueId()));
		return String.join("&7, ", names);
	}

	private String allyNames(Clan clan) {
		List<String> names = new ArrayList<>();
		for (UUID id : clan.getAllies())
			clans.getClan(id).ifPresent(a -> names.add(a.getName()));
		return String.join("&7, ", names);
	}

	private String clanPosition(Clan clan) {
		List<Clan> all = new ArrayList<>(clans.getAllClans());
		Collections.sort(all, (a, b) -> Double.compare(b.getPoints(), a.getPoints()));
		for (int i = 0; i < all.size(); i++)
			if (all.get(i).getUniqueId().equals(clan.getUniqueId()))
				return String.valueOf(i + 1);
		return "-";
	}

	private double metric(Clan c, String type) {
		switch (type) {
		case "kills":
			return c.getKills();
		case "deaths":
			return c.getDeaths();
		case "kdr":
			return c.getDeaths() == 0 ? c.getKills() : (double) c.getKills() / c.getDeaths();
		case "koth-captures":
			return c.getKothCaptures();
		case "level":
			return c.getLevel();
		case "best-killstreak":
			return bestStreak(c);
		default:
			return c.getPoints();
		}
	}

	private String metricDisplay(Clan c, String type) {
		return type.equals("kdr") ? ratio(c.getKills(), c.getDeaths())
				: type.equals("points") ? String.format(Locale.US, "%.2f", c.getPoints())
						: String.valueOf((long) metric(c, type));
	}

	private String ratio(long kills, long deaths) {
		return deaths == 0 ? String.valueOf(kills) : String.format(Locale.US, "%.2f", (double) kills / deaths);
	}

	private long bestStreak(Clan clan) {
		long best = 0;
		for (ClanMember m : clan.getMembers().values())
			best = Math.max(best, m.getBestKillstreak());
		return best;
	}

	private String bestStreakPlayer(Clan clan) {
		String name = "---";
		long best = 0;
		for (ClanMember m : clan.getMembers().values())
			if (m.getBestKillstreak() > best) {
				best = m.getBestKillstreak();
				name = m.getName();
			}
		return name;
	}

	private String leaderboardTitle(String type) {
		switch (type.toLowerCase(Locale.ROOT)) {
		case "kdr":
			return "KDR";
		case "koth-captures":
			return "KoTH Captures";
		case "best-killstreak":
			return "Best Killstreak";
		default:
			String normalized = type.toLowerCase(Locale.ROOT);
			return Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
		}
	}

	private long clanXpRequired(Clan clan) {
		return Clan.xpRequiredForNextLevel(clan.getLevel(), config.getBaseXp(), config.getIncreasePerLevel());
	}

	private String clanProgressPercent(Clan clan) {
		long required = clanXpRequired(clan);
		if (required <= 0L)
			return "0";
		return String.valueOf(Math.min(100L, Math.round((double) clan.getLevelXp() * 100.0D / required)));
	}

	private String clanProgressBar(Clan clan) {
		int blocks = config.getProgressBarTotalBlocks();
		int filled = (int) Math.round((Double.parseDouble(clanProgressPercent(clan)) / 100.0D) * blocks);
		StringBuilder bar = new StringBuilder();
		for (int i = 0; i < blocks; i++) {
			bar.append(i < filled ? config.getProgressBarCompletedColor() : config.getProgressBarIncompleteColor());
			bar.append(config.getProgressBarIdentifier());
		}
		return bar.toString();
	}

	private CommandResult chatCommand(Player player, CommandContext c) {
		if (c.getArgumentCount() == 1)
			return chatToggle(player, c, false);
		if (c.getArgumentCount() == 2 && c.getArgument(1).equalsIgnoreCase("ally"))
			return chatToggle(player, c, true);
		return help(player, c);
	}

	private CommandResult rally(Player player, CommandContext c) {
		if (c.getArgumentCount() != 1)
			return help(player, c);
		Clan clan = requireClan(player);
		org.bukkit.Location location = player.getLocation();
		rallyService.set(clan.getUniqueId(), location, config.getRallyDurationSeconds(), player.getName(), () -> {
			Clan current = clans.getClan(clan.getUniqueId()).orElse(null);
			if (current != null)
				notifyClan(current, "clans.rally.expired", Collections.<String, String>emptyMap());
		});
		Map<String, String> values = map("player", player.getName(), "x", String.valueOf(location.getBlockX()), "y",
				String.valueOf(location.getBlockY()), "z", String.valueOf(location.getBlockZ()), "world",
				location.getWorld().getName());
		notifyClan(clan, "clans.rally.set", values);
		return CommandResult.SUCCESS;
	}

	private CommandResult pvpToggle(Player player, CommandContext c) {
		if (c.getArgumentCount() != 1)
			return help(player, c);
		Clan clan = requireClan(player);
		requirePermission(player, ClanPermission.PVP);
		boolean enabled = !clan.isPvpEnabled();
		complete(player, clans.setPvpEnabled(player.getUniqueId(), enabled),
				() -> notifyClan(clans.getClan(clan.getUniqueId()).orElse(clan),
						enabled ? "clans.combat.pvp-enabled" : "clans.combat.pvp-disabled",
						Collections.<String, String>emptyMap()));
		return CommandResult.SUCCESS;
	}

	private CommandResult chatToggle(Player player, CommandContext c, boolean ally) {
		if ((!ally && c.getArgumentCount() != 1) || (ally && c.getArgumentCount() != 2))
			return help(player, c);
		Clan own = clans.getClanByMember(player.getUniqueId()).orElse(null);
		if (own == null) {
			send(player, "clans.general.no-clan");
			return CommandResult.SUCCESS;
		}
		if (ally && own.getAllies().isEmpty()) {
			send(player, "clans.chat.no-allies");
			return CommandResult.SUCCESS;
		}
		boolean enabled = chatListener.toggle(player.getUniqueId(), ally);
		send(player, ally ? (enabled ? "clans.chat.ally-enabled" : "clans.chat.ally-disabled")
				: (enabled ? "clans.chat.clan-enabled" : "clans.chat.clan-disabled"));
		return CommandResult.SUCCESS;
	}

	private Clan requireClan(Player player) {
		return clans.getClanByMember(player.getUniqueId()).orElseThrow(() -> new IllegalStateException("no-clan"));
	}

	private void requirePermission(Player player, ClanPermission permission) {
		if (!clans.canManage(player.getUniqueId(), permission))
			throw new IllegalStateException("no-rank-permission");
	}

	private ClanMember findMember(Clan clan, String name) {
		for (ClanMember member : clan.getMembers().values())
			if (member.getName().equalsIgnoreCase(name))
				return member;
		return null;
	}

	private void refundClanCreation(Player chargedPlayer, double amount, Throwable creationError, Player notifyPlayer) {
		EconomyResult refund = economy.deposit(chargedPlayer.getUniqueId(), amount);
		if (!refund.isSuccess()) {
			Bukkit.getLogger()
					.severe("[gdibCore] Clan creation failed and the creation-fee refund also failed for "
							+ chargedPlayer.getName() + " (" + chargedPlayer.getUniqueId() + "). Amount: " + amount
							+ ". Economy provider: " + economy.getProviderName() + ". Creation error: "
							+ rootMessage(creationError) + ". Refund error: " + refund.getMessage());
			if (notifyPlayer != null && notifyPlayer.isOnline())
				send(notifyPlayer, "clans.create.refund-failed", map("cost", economy.format(amount)));
			return;
		}
		if (notifyPlayer != null && notifyPlayer.isOnline()) {
			sendError(notifyPlayer, rootMessage(creationError));
			send(notifyPlayer, "clans.create.refunded", map("cost", economy.format(amount)));
		}
	}

	private void complete(Player player, CompletableFuture<Void> future, Runnable success) {
		future.whenComplete((ignored, error) -> Bukkit.getScheduler()
				.runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
					if (!player.isOnline())
						return;
					if (error != null) {
						sendError(player, rootMessage(error));
						return;
					}
					success.run();
				}));
	}

	private <T> void complete(Player player, CompletableFuture<T> future, Consumer<T> success) {
		future.whenComplete(
				(value, error) -> Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("gdibCore"), () -> {
					if (!player.isOnline())
						return;
					if (error != null) {
						sendError(player, rootMessage(error));
						return;
					}
					success.accept(value);
				}));
	}

	private void broadcast(Clan clan, String path, Map<String, String> placeholders, UUID... excluded) {
		for (UUID memberId : clan.getMembers().keySet()) {
			boolean isExcluded = false;

			for (UUID excludedId : excluded) {
				if (memberId.equals(excludedId)) {
					isExcluded = true;
					break;
				}
			}

			if (isExcluded)
				continue;

			Player online = Bukkit.getPlayer(memberId);
			if (online != null) {
				send(online, path, placeholders);
			}
		}
	}

	private void sendError(Player player, String reason) {
		if (reason == null) {
			send(player, "clans.errors.invalid-state");
			return;
		}
		switch (reason) {
		case "name-taken":
			send(player, "clans.general.name-taken");
			break;
		case "already-in-clan":
			send(player, "clans.general.already-in-clan");
			break;
		case "target-already-member":
			send(player, "clans.general.target-already-member");
			break;
		case "target-already-in-clan":
			send(player, "clans.general.target-already-in-clan");
			break;
		case "no-clan":
			send(player, "clans.general.no-clan");
			break;
		case "clan-not-found":
			send(player, "clans.general.clan-not-found");
			break;
		case "already-pending":
			send(player, "clans.invitations.already-pending");
			break;
		case "no-pending":
			send(player, "clans.invitations.no-pending");
			break;
		case "expired":
			send(player, "clans.invitations.expired");
			break;
		case "clan-full":
			send(player, "clans.members.full");
			break;
		case "leader-transfer-required":
			send(player, "clans.members.leader-transfer-required");
			break;
		case "not-member":
			send(player, "clans.members.not-member");
			break;
		case "cannot-target-higher-rank":
			send(player, "clans.errors.cannot-target-higher-rank");
			break;
		case "cannot-target-self":
			send(player, "clans.errors.cannot-target-self");
			break;
		case "cannot-promote":
			send(player, "clans.ranks.cannot-promote");
			break;
		case "cannot-demote":
			send(player, "clans.ranks.cannot-demote");
			break;
		case "no-rank-permission":
			send(player, "general.no-permission");
			break;
		case "clan-loading":
			send(player, "clans.errors.clan-loading");
			break;
		case "cannot-ally-self":
			send(player, "clans.relations.self-alliance");
			break;
		case "already-allied":
			send(player, "clans.relations.already-allied");
			break;
		case "alliance-request-pending":
			send(player, "clans.relations.request-pending");
			break;
		case "no-alliance-request":
			send(player, "clans.relations.no-pending");
			break;
		case "incoming-alliance-request":
			send(player, "clans.relations.ally-request-received");
			break;
		case "max-allies":
			send(player, "clans.relations.limit-reached");
			break;
		case "not-allied":
			send(player, "clans.relations.no-alliance");
			break;
		default:
			send(player, "clans.errors.invalid-state");
			break;
		}
	}

	private void send(Player player, String path) {
		player.sendMessage(messages.get(path));
	}

	private void send(Player player, String path, Map<String, String> values) {
		player.sendMessage(messages.get(path, values));
	}

	private Map<String, String> map(Object... values) {
		Map<String, String> map = new HashMap<>();
		for (int i = 0; i + 1 < values.length; i += 2)
			map.put(String.valueOf(values[i]), String.valueOf(values[i + 1]));
		return map;
	}

	private String rootMessage(Throwable error) {
		Throwable cause = error;
		while (cause.getCause() != null)
			cause = cause.getCause();
		return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
	}

	@Override
	public List<String> tabComplete(CommandContext context) {
		if (context.getArgumentCount() == 1)
			return Arrays.asList("create", "rename", "tag", "disband", "invite", "uninvite", "accept", "join", "deny",
					"leave", "kick", "promote", "demote", "setleader", "ally", "unally", "break", "chat", "pvp", "ff",
					"rally", "info", "information", "who", "show", "stats", "statistics", "top", "leaderboard", "lb",
					"list", "help");
		if (context.getArgumentCount() == 2 && context.getArgument(0) != null) {
			String sub = context.getArgument(0).toLowerCase(Locale.ROOT);
			if ("tag".equals(sub))
				return Collections.singletonList("clear");
			if ("invite".equals(sub)) {
				List<String> names = new ArrayList<>();
				for (Player online : Bukkit.getOnlinePlayers())
					names.add(online.getName());
				return names;
			}
			if ("break".equals(sub))
				return Collections.singletonList("ally");
			if (Arrays.asList("ally", "accept", "join", "unally", "info", "information", "who", "show", "stats",
					"statistics").contains(sub)) {
				List<String> names = new ArrayList<>();
				for (Clan clan : clans.getAllClans())
					names.add(clan.getName());
				return names;
			}
			if (Arrays.asList("uninvite", "kick", "promote", "demote", "setleader").contains(sub)) {
				if (!(context.getSender() instanceof Player))
					return Collections.emptyList();
				Clan clan = clans.getClanByMember(((Player) context.getSender()).getUniqueId()).orElse(null);
				if (clan == null)
					return Collections.emptyList();
				List<String> names = new ArrayList<>();
				for (ClanMember member : clan.getMembers().values())
					names.add(member.getName());
				return names;
			}
			if (Arrays.asList("top", "leaderboard", "lb").contains(sub))
				return Arrays.asList("points", "kills", "deaths", "kdr", "koth-captures", "level", "best-killstreak");
			if ("help".equals(sub) || "list".equals(sub))
				return Arrays.asList("1", "2", "3", "4");
		}
		if (context.getArgumentCount() == 3 && "break".equalsIgnoreCase(context.getArgument(0))
				&& "ally".equalsIgnoreCase(context.getArgument(1))) {
			List<String> names = new ArrayList<>();
			for (Clan clan : clans.getAllClans())
				names.add(clan.getName());
			return names;
		}
		return Collections.emptyList();
	}

}
