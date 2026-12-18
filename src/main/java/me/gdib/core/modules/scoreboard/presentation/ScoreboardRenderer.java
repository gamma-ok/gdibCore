package me.gdib.core.modules.scoreboard.presentation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;

import me.gdib.core.common.text.TextFormatter;
import me.gdib.core.modules.scoreboard.config.ScoreboardBoardConfig;
import me.gdib.core.modules.scoreboard.config.ScoreboardConfig;
import me.gdib.core.modules.scoreboard.placeholder.ScoreboardPlaceholderResolver;
import me.gdib.core.modules.scoreboard.cooldown.ScoreboardCooldownProvider;

/**
 * Creates and incrementally updates one independent Bukkit sidebar per player.
 */
public final class ScoreboardRenderer {

	private static final int MAX_LINES = 15;
	private static final String OBJECTIVE_NAME = "gdibcore";

	private final ScoreboardManager scoreboardManager;
	private final TextFormatter textFormatter;
	private final ScoreboardPlaceholderResolver placeholderResolver;
	private final Logger logger;
	private final ScoreboardCooldownProvider cooldownProvider;
	private final Map<UUID, Scoreboard> previousScoreboards = new HashMap<>();
	private final Map<UUID, PlayerBoardState> activeScoreboards = new HashMap<>();
	private final Set<String> reportedWarnings = new HashSet<>();

	public ScoreboardRenderer(ScoreboardManager scoreboardManager, TextFormatter textFormatter,
			ScoreboardPlaceholderResolver placeholderResolver, ScoreboardCooldownProvider cooldownProvider,
			Logger logger) {
		this.scoreboardManager = Objects.requireNonNull(scoreboardManager, "Scoreboard manager cannot be null");
		this.textFormatter = Objects.requireNonNull(textFormatter, "Text formatter cannot be null");
		this.placeholderResolver = Objects.requireNonNull(placeholderResolver, "Placeholder resolver cannot be null");
		this.cooldownProvider = cooldownProvider;
		this.logger = Objects.requireNonNull(logger, "Logger cannot be null");
	}

	public void show(Player player, ScoreboardConfig config, ScoreboardBoardConfig board) {
		String title = config.getTitleFrames().isEmpty() ? "gdibCore" : config.getTitleFrames().get(0);
		String footer = config.getFooterFrames().isEmpty() ? "" : config.getFooterFrames().get(0);
		show(player, config, board, title, footer);
	}

	public void show(Player player, ScoreboardConfig config, ScoreboardBoardConfig board, String titleFrame,
			String footerFrame) {
		Objects.requireNonNull(player, "Player cannot be null");
		Objects.requireNonNull(config, "Scoreboard config cannot be null");
		Objects.requireNonNull(board, "Board config cannot be null");

		UUID playerId = player.getUniqueId();
		previousScoreboards.putIfAbsent(playerId, player.getScoreboard());
		PlayerBoardState existing = activeScoreboards.get(playerId);
		if (existing != null && existing.boardId.equals(board.getId())
				&& player.getScoreboard() == existing.scoreboard) {
			refreshExisting(player, existing, board, titleFrame, footerFrame);
			return;
		}

		Scoreboard scoreboard = scoreboardManager.getNewScoreboard();
		Objective objective = scoreboard.registerNewObjective(OBJECTIVE_NAME, "dummy");
		objective.setDisplaySlot(DisplaySlot.SIDEBAR);
		objective.setDisplayName(formatTitle(player, titleFrame, "title:" + board.getId()));

		List<RenderedLine> lines = expandLines(player, board.getLines(), footerFrame);
		if (lines.size() > MAX_LINES) {
			logger.warning("Scoreboard board '" + board.getId() + "' contains " + lines.size()
					+ " rendered lines; Minecraft 1.8 supports at most " + MAX_LINES
					+ ". Extra lines will not be displayed.");
		}

		int visibleLines = Math.min(lines.size(), MAX_LINES);
		PlayerBoardState state = new PlayerBoardState(scoreboard, objective, board.getId());
		for (int index = 0; index < visibleLines; index++) {
			RenderedLine rendered = lines.get(index);
			String entry = uniqueEntry(ScoreboardLineSplitter.split(textFormatter.colorize(rendered.text)).getEntry(),
					index);
			Team team = addLine(scoreboard, objective, board.getId(), index, rendered.text, entry,
					visibleLines - index);
			state.teams.add(team);
			state.entries.add(entry);
			state.lines.add(rendered.text);
			if (rendered.footer)
				state.footerIndices.add(index);
		}
		activeScoreboards.put(playerId, state);
		player.setScoreboard(scoreboard);
	}

	/** Updates only the title for the specified player. */
	public void updateTitle(Player player, String titleFrame) {
		if (player == null) {
			return;
		}
		PlayerBoardState state = activeScoreboards.get(player.getUniqueId());
		if (state != null) {
			state.objective.setDisplayName(formatTitle(player, titleFrame, "title:" + state.boardId));
		}
	}

	/** Updates only the footer team fields for the specified player. */
	public void updateFooter(Player player, String footerFrame) {
		if (player == null) {
			return;
		}
		PlayerBoardState state = activeScoreboards.get(player.getUniqueId());
		if (state == null) {
			return;
		}
		String resolved = placeholderResolver.resolve(player, footerFrame == null ? "" : footerFrame);
		for (Integer index : new ArrayList<Integer>(state.footerIndices)) {
			if (index == null || index < 0 || index >= state.teams.size()) {
				continue;
			}
			updateRenderedLine(state, index, resolved, "footer");
		}
	}

	/**
	 * Updates all three Minecraft 1.8 scoreboard line segments. The entry is not
	 * merely a spacer: it contains the middle portion of a long line and must be
	 * replaced when an animated footer frame changes its text.
	 */
	private void updateRenderedLine(PlayerBoardState state, int index, String rawLine, String lineKey) {
		String colored = textFormatter.colorize(rawLine == null ? "" : rawLine);
		ScoreboardLineSplitter.SplitLine split = ScoreboardLineSplitter.split(colored);
		String oldEntry = state.entries.get(index);
		String newEntry = uniqueEntry(split.getEntry(), index);
		Team team = state.teams.get(index);

		if (!oldEntry.equals(newEntry)) {
			team.removeEntry(oldEntry);
			state.scoreboard.resetScores(oldEntry);
			team.addEntry(newEntry);
			state.entries.set(index, newEntry);
			state.objective.getScore(newEntry).setScore(state.teams.size() - index);
		}

		applyLine(team, state.boardId, lineKey, split);
		state.lines.set(index, rawLine == null ? "" : rawLine);
	}

	/**
	 * Re-resolves dynamic placeholders while retaining the same Bukkit Scoreboard
	 * instance.
	 */
	private void refreshExisting(Player player, PlayerBoardState state, ScoreboardBoardConfig board, String titleFrame,
			String footerFrame) {
		state.objective.setDisplayName(formatTitle(player, titleFrame, "title:" + state.boardId));
		List<RenderedLine> lines = expandLines(player, board.getLines(), footerFrame);
		int visible = Math.min(lines.size(), MAX_LINES);
		int previousCount = state.teams.size();
		while (state.teams.size() > visible) {
			int last = state.teams.size() - 1;
			Team removed = state.teams.remove(last);
			String entry = state.entries.remove(last);
			state.scoreboard.resetScores(entry);
			removed.unregister();
			state.lines.remove(last);
			state.footerIndices.remove(last);
		}
		for (int index = 0; index < visible; index++) {
			RenderedLine rendered = lines.get(index);
			if (index >= state.teams.size()) {
				String entry = uniqueEntry(
						ScoreboardLineSplitter.split(textFormatter.colorize(rendered.text)).getEntry(), index);
				Team team = addLine(state.scoreboard, state.objective, board.getId(), index, rendered.text, entry,
						visible - index);
				state.teams.add(team);
				state.entries.add(entry);
				state.lines.add(rendered.text);
			} else if (!Objects.equals(state.lines.get(index), rendered.text)) {
				updateRenderedLine(state, index, rendered.text, Integer.toString(index));
			}
			if (rendered.footer)
				state.footerIndices.add(index);
			else
				state.footerIndices.remove(index);
		}
		if (previousCount != visible) {
			for (int index = 0; index < visible; index++) {
				state.objective.getScore(state.entries.get(index)).setScore(visible - index);
			}
		}
	}

	private Team addLine(Scoreboard scoreboard, Objective objective, String boardId, int index, String rawLine,
			String entry, int score) {
		String teamName = "gdc" + index;
		Team team = scoreboard.registerNewTeam(teamName);
		team.addEntry(entry);
		ScoreboardLineSplitter.SplitLine split = ScoreboardLineSplitter
				.split(textFormatter.colorize(rawLine == null ? "" : rawLine));
		applyLine(team, boardId, Integer.toString(index), split);
		objective.getScore(entry).setScore(score);
		return team;
	}

	private String uniqueEntry(String middle, int index) {
		// The formatting token is invisible but makes repeated middle segments unique.
		return middle + ChatColor.values()[index].toString();
	}

	private void applyLine(Team team, String boardId, String lineKey, ScoreboardLineSplitter.SplitLine split) {
		team.setPrefix(split.getPrefix());
		team.setSuffix(split.getSuffix());
		if (split.isTruncated()) {
			warnOnce("line:" + boardId + ":" + lineKey,
					"Scoreboard line exceeds the Minecraft 1.8 sidebar capacity: board='" + boardId + "', line="
							+ lineKey + ", originalLength=" + split.getOriginalLength() + ", prefix="
							+ split.getPrefixLength() + "/" + ScoreboardLineSplitter.PREFIX_LIMIT + ", entry="
							+ split.getEntryLength() + "/" + ScoreboardLineSplitter.ENTRY_CONTENT_LIMIT + ", suffix="
							+ split.getSuffixLength() + "/" + ScoreboardLineSplitter.SUFFIX_LIMIT
							+ ". The line has been shortened to fit.");
		}
	}

	private String formatTitle(Player player, String rawTitle, String warningKey) {
		String resolved = placeholderResolver.resolve(player, rawTitle == null ? "" : rawTitle);
		String title = textFormatter.colorize(resolved);
		if (title.length() > 32) {
			warnOnce(warningKey + ":length",
					"Scoreboard title exceeds the 32-character Minecraft objective limit; it will be shortened.");
			title = ScoreboardLineSplitter.truncateSafely(title, 32);
		}
		return title;
	}

	private List<RenderedLine> expandLines(Player player, List<String> source, String footerFrame) {
		List<RenderedLine> result = new ArrayList<>();
		String footer = placeholderResolver.resolve(player, footerFrame == null ? "" : footerFrame);

		int fixedRows = 0;
		for (String configuredLine : source) {
			if (configuredLine == null) {
				fixedRows++;
			} else if (!ScoreboardCooldownProvider.SECTION_TOKEN.equalsIgnoreCase(configuredLine.trim())
					&& !"<cooldown-entries>".equalsIgnoreCase(configuredLine.trim())) {
				fixedRows++;
			}
		}
		int cooldownRowBudget = Math.max(0, MAX_LINES - fixedRows);

		for (String line : source) {
			if ("<scoreboard-footer>".equalsIgnoreCase(line.trim())) {
				result.add(new RenderedLine(footer, true));
				continue;
			}
			if (ScoreboardCooldownProvider.SECTION_TOKEN.equalsIgnoreCase(line.trim())) {
				List<String> cooldownLines = cooldownProvider == null ? Collections.singletonList("")
						: cooldownProvider.getLines(player, cooldownRowBudget);
				for (String cooldownLine : cooldownLines) {
					result.add(new RenderedLine(placeholderResolver.resolve(player, cooldownLine), false));
				}
				continue;
			}
			if ("<cooldown-entries>".equalsIgnoreCase(line.trim())) {
				// This token is only meaningful inside cooldown-section.lines.
				// It is not a standalone board line.
				continue;
			}
			result.add(new RenderedLine(placeholderResolver.resolve(player, line), false));
		}
		return Collections.unmodifiableList(result);
	}

	private void warnOnce(String key, String message) {
		if (reportedWarnings.add(key)) {
			logger.warning(message);
		}
	}

	public void remove(Player player) {
		if (player == null) {
			return;
		}
		UUID playerId = player.getUniqueId();
		previousScoreboards.remove(playerId);
		activeScoreboards.remove(playerId);
	}

	public void shutdown(Iterable<? extends Player> onlinePlayers) {
		for (Player player : onlinePlayers) {
			if (player == null) {
				continue;
			}
			Scoreboard previous = previousScoreboards.remove(player.getUniqueId());
			player.setScoreboard(previous == null ? scoreboardManager.getMainScoreboard() : previous);
		}
		previousScoreboards.clear();
		activeScoreboards.clear();
		reportedWarnings.clear();
	}

	private static final class RenderedLine {
		private final String text;
		private final boolean footer;

		private RenderedLine(String text, boolean footer) {
			this.text = text;
			this.footer = footer;
		}
	}

	private static final class PlayerBoardState {
		private final Scoreboard scoreboard;
		private final Objective objective;
		private final String boardId;
		private final List<Team> teams = new ArrayList<>();
		private final List<String> entries = new ArrayList<>();
		private final List<String> lines = new ArrayList<>();
		private final Set<Integer> footerIndices = new HashSet<>();

		private PlayerBoardState(Scoreboard scoreboard, Objective objective, String boardId) {
			this.scoreboard = scoreboard;
			this.objective = objective;
			this.boardId = boardId;
		}
	}
}
