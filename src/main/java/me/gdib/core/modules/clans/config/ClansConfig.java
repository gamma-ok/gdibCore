package me.gdib.core.modules.clans.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

/** Validated runtime settings for the Clans module. */
public final class ClansConfig {
	private final int nameMinLength;
	private final int nameMaxLength;
	private final int tagMinLength;
	private final int tagMaxLength;
	private final List<String> deniedTagColors;
	private final int defaultMaxMembers;
	private final int defaultMaxAllies;
	private final boolean removeContributedPointsOnLeave;
	private final double createCost;
	private final double killPoints;
	private final double deathPoints;
	private final double kothPoints;
	private final boolean killXpEnabled, kothXpEnabled, deathXpEnabled;
	private final long killXp;
	private final long kothXp;
	private final long deathXp;
	private final long baseXp;
	private final long increasePerLevel;
	private final String dateFormat;
	private final String clanChatFormat;
	private final String allyChatFormat;
	private final int invitationTimeoutSeconds;
	private final String invitationAcceptText;
	private final List<String> invitationAcceptHover;
	private final String invitationDenyText;
	private final List<String> invitationDenyHover;
	private final int rallyDurationSeconds;
	private final boolean protectMembers;
	private final boolean protectAllies;
	private final boolean memberTooltipEnabled;
	private final String memberOnlineColor;
	private final String memberOfflineColor;
	private final boolean showMemberClanKills;
	private final String memberKillsFormat;
	private final String progressBarIdentifier;
	private final int progressBarTotalBlocks;
	private final String progressBarCompletedColor;
	private final String progressBarIncompleteColor;
	private final boolean tabDisplayEnabled, tabBracketsEnabled, tabBracketsInheritColor;
	private final String tabBracketColor, tabBracketOpening, tabBracketClosing, tabContentColor, tabDisplaySeparator;

	private ClansConfig(FileConfiguration config) {
		Objects.requireNonNull(config, "Clans configuration cannot be null");
		nameMinLength = positiveInt(config, "clans.name.min-length", 3);
		nameMaxLength = positiveInt(config, "clans.name.max-length", 8);
		tagMinLength = positiveInt(config, "clans.tag.min-length", 3);
		tagMaxLength = positiveInt(config, "clans.tag.max-length", 8);
		if (nameMinLength > nameMaxLength || tagMinLength > tagMaxLength)
			throw new IllegalArgumentException("Clans minimum name/tag length cannot exceed its maximum length");
		List<String> denied = config.getStringList("clans.tag.deny-colors");
		List<String> normalizedDenied = new ArrayList<>();
		for (String code : denied) {
			if (code == null || !code.matches("(?i)&[0-9A-FK-OR]"))
				throw new IllegalArgumentException("Invalid denied tag color code: " + code);
			normalizedDenied.add(code.toLowerCase(Locale.ROOT));
		}
		deniedTagColors = Collections.unmodifiableList(normalizedDenied);
		defaultMaxMembers = positiveInt(config, "clans.default.max-members", 10);
		defaultMaxAllies = nonNegativeInt(config, "clans.default.max-allies", 3);
		removeContributedPointsOnLeave = config.getBoolean("clans.members.remove-contributed-points-on-leave", true);
		createCost = nonNegativeFinite(config, "clans.create-cost", 0.0);
		killPoints = nonNegativeFinite(config, "points.kill-points", 2.0);
		deathPoints = nonNegativeFinite(config, "points.death-points", 0.5);
		kothPoints = nonNegativeFinite(config, "points.capture-koth", 25.0);
		killXpEnabled = config.getBoolean("experience.rewards.kill.enabled", true);
		kothXpEnabled = config.getBoolean("experience.rewards.koth-capture.enabled", true);
		deathXpEnabled = config.getBoolean("experience.penalties.death.enabled", true);
		killXp = killXpEnabled ? nonNegativeLong(config, "experience.rewards.kill.xp", 25L) : 0L;
		kothXp = kothXpEnabled ? nonNegativeLong(config, "experience.rewards.koth-capture.xp", 200L) : 0L;
		deathXp = deathXpEnabled ? nonNegativeLong(config, "experience.penalties.death.xp", 5L) : 0L;
		baseXp = positiveLong(config, "experience.progression.base-xp", 100L);
		increasePerLevel = nonNegativeLong(config, "experience.progression.increase-per-level", 25L);
		dateFormat = optionalString(config, "information.date-format", "MM/dd/yyyy");
		clanChatFormat = requiredString(config, "chat.clan-format", "&3(Clan) {player}: &e{message}");
		allyChatFormat = requiredString(config, "chat.ally-format", "&9(Ally) &7({clan}) &9{player}: &e{message}");
		invitationTimeoutSeconds = positiveInt(config, "invitations.timeout-seconds", 60);
		invitationAcceptText = requiredString(config, "interactive-buttons.accept.text", "&8[&aACCEPT&8]");
		invitationAcceptHover = Collections
				.unmodifiableList(new ArrayList<>(config.getStringList("interactive-buttons.accept.hover")));
		invitationDenyText = requiredString(config, "interactive-buttons.deny.text", "&8[&cDECLINE&8]");
		invitationDenyHover = Collections
				.unmodifiableList(new ArrayList<>(config.getStringList("interactive-buttons.deny.hover")));
		rallyDurationSeconds = positiveInt(config, "rally.duration-seconds", 180);
		protectMembers = config.getBoolean("combat.protect-members", true);
		protectAllies = config.getBoolean("combat.protect-allies", true);
		memberTooltipEnabled = config.getBoolean("information.member-list.tooltip-enabled", true);
		memberOnlineColor = Objects.requireNonNull(config.getString("information.member-list.online-color", "&a"));
		memberOfflineColor = Objects.requireNonNull(config.getString("information.member-list.offline-color", "&7"));
		showMemberClanKills = config.getBoolean("information.member-list.show-clan-kills", true);
		memberKillsFormat = requiredString(config, "information.member-list.kills-format", "&2[<kills>]");
		progressBarIdentifier = requiredString(config, "progress-bar.identifier", "|");
		progressBarTotalBlocks = positiveInt(config, "progress-bar.total-blocks", 20);
		progressBarCompletedColor = requiredString(config, "progress-bar.completed-color", "&a");
		progressBarIncompleteColor = requiredString(config, "progress-bar.incomplete-color", "&7");
		tabDisplayEnabled = config.getBoolean("display.tab.enabled", true);
		tabBracketsEnabled = config.getBoolean("display.tab.format.brackets.enabled", true);
		tabBracketsInheritColor = config.getBoolean("display.tab.format.brackets.inherit-color", false);
		tabBracketColor = color(config.getString("display.tab.format.brackets.color", "&8"));
		tabBracketOpening = color(optionalString(config, "display.tab.format.brackets.opening", "["));
		tabBracketClosing = color(optionalString(config, "display.tab.format.brackets.closing", "]"));
		tabContentColor = color(optionalString(config, "display.tab.format.content-color", "&7"));
		tabDisplaySeparator = optionalString(config, "display.tab.format.separator", " ");
	}

	public static ClansConfig load(FileConfiguration config) {
		return new ClansConfig(config);
	}

	private static int positiveInt(FileConfiguration c, String path, int fallback) {
		int value = c.getInt(path, fallback);
		if (value <= 0)
			throw new IllegalArgumentException(path + " must be greater than zero");
		return value;
	}

	private static int nonNegativeInt(FileConfiguration c, String path, int fallback) {
		int value = c.getInt(path, fallback);
		if (value < 0)
			throw new IllegalArgumentException(path + " cannot be negative");
		return value;
	}

	private static long positiveLong(FileConfiguration c, String path, long fallback) {
		long value = c.getLong(path, fallback);
		if (value <= 0L)
			throw new IllegalArgumentException(path + " must be greater than zero");
		return value;
	}

	private static long nonNegativeLong(FileConfiguration c, String path, long fallback) {
		long value = c.getLong(path, fallback);
		if (value < 0L)
			throw new IllegalArgumentException(path + " cannot be negative");
		return value;
	}

	private static double nonNegativeFinite(FileConfiguration c, String path, double fallback) {
		double value = c.getDouble(path, fallback);
		if (!Double.isFinite(value) || value < 0.0)
			throw new IllegalArgumentException(path + " must be finite and non-negative");
		return value;
	}

	private static String optionalString(FileConfiguration c, String path, String fallback) {
		String value = c.getString(path, fallback);
		return value == null ? fallback : value;
	}

	private static String color(String value) {
		return org.bukkit.ChatColor.translateAlternateColorCodes('&', value == null ? "" : value);
	}

	private static String requiredString(FileConfiguration c, String path, String fallback) {
		String value = c.getString(path, fallback);
		if (value == null || value.trim().isEmpty())
			throw new IllegalArgumentException(path + " cannot be empty");
		return value;
	}

	public int getNameMinLength() {
		return nameMinLength;
	}

	public int getNameMaxLength() {
		return nameMaxLength;
	}

	public int getTagMinLength() {
		return tagMinLength;
	}

	public int getTagMaxLength() {
		return tagMaxLength;
	}

	public List<String> getDeniedTagColors() {
		return deniedTagColors;
	}

	public int getDefaultMaxMembers() {
		return defaultMaxMembers;
	}

	public int getDefaultMaxAllies() {
		return defaultMaxAllies;
	}

	public boolean isRemoveContributedPointsOnLeave() {
		return removeContributedPointsOnLeave;
	}

	public double getCreateCost() {
		return createCost;
	}

	public double getKillPoints() {
		return killPoints;
	}

	public double getDeathPoints() {
		return deathPoints;
	}

	public double getKothPoints() {
		return kothPoints;
	}

	public long getKillXp() {
		return killXp;
	}

	public long getKothXp() {
		return kothXp;
	}

	public long getDeathXp() {
		return deathXp;
	}

	public long getBaseXp() {
		return baseXp;
	}

	public long getIncreasePerLevel() {
		return increasePerLevel;
	}

	public String getDateFormat() {
		return dateFormat;
	}

	public String getClanChatFormat() {
		return clanChatFormat;
	}

	public String getAllyChatFormat() {
		return allyChatFormat;
	}

	public int getInvitationTimeoutSeconds() {
		return invitationTimeoutSeconds;
	}

	public String getInvitationAcceptText() {
		return invitationAcceptText;
	}

	public List<String> getInvitationAcceptHover() {
		return invitationAcceptHover;
	}

	public String getInvitationDenyText() {
		return invitationDenyText;
	}

	public List<String> getInvitationDenyHover() {
		return invitationDenyHover;
	}

	public int getRallyDurationSeconds() {
		return rallyDurationSeconds;
	}

	public boolean isProtectMembers() {
		return protectMembers;
	}

	public boolean isProtectAllies() {
		return protectAllies;
	}

	public boolean isMemberTooltipEnabled() {
		return memberTooltipEnabled;
	}

	public String getMemberOnlineColor() {
		return memberOnlineColor;
	}

	public String getMemberOfflineColor() {
		return memberOfflineColor;
	}

	public boolean isShowMemberClanKills() {
		return showMemberClanKills;
	}

	public String getMemberKillsFormat() {
		return memberKillsFormat;
	}

	public String getProgressBarIdentifier() {
		return progressBarIdentifier;
	}

	public int getProgressBarTotalBlocks() {
		return progressBarTotalBlocks;
	}

	public String getProgressBarCompletedColor() {
		return progressBarCompletedColor;
	}

	public String getProgressBarIncompleteColor() {
		return progressBarIncompleteColor;
	}

	public boolean isTabDisplayEnabled() {
		return tabDisplayEnabled;
	}

	public boolean isTabBracketsEnabled() {
		return tabBracketsEnabled;
	}

	public boolean isTabBracketsInheritColor() {
		return tabBracketsInheritColor;
	}

	public String getTabBracketColor() {
		return tabBracketColor;
	}

	public String getTabBracketOpening() {
		return tabBracketOpening;
	}

	public String getTabBracketClosing() {
		return tabBracketClosing;
	}

	public String getTabContentColor() {
		return tabContentColor;
	}

	public String getTabDisplaySeparator() {
		return tabDisplaySeparator;
	}
}
