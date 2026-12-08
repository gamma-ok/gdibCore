package me.gdib.core.modules.scoreboard.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.bukkit.configuration.file.FileConfiguration;

/** Immutable representation of one file inside modules/scoreboard/boards/. */
public final class ScoreboardBoardConfig {

    private final String id;
    private final List<String> lines;

    private ScoreboardBoardConfig(String id, List<String> lines) {
        this.id = id;
        this.lines = Collections.unmodifiableList(lines);
    }

    public static ScoreboardBoardConfig load(String id, FileConfiguration yaml) {
        Objects.requireNonNull(id, "Board identifier cannot be null");
        Objects.requireNonNull(yaml, "Board YAML cannot be null");
        List<String> lines = new ArrayList<>(yaml.getStringList("lines"));
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("Board '" + id + "' must define a non-empty lines list");
        }
        return new ScoreboardBoardConfig(id, lines);
    }

    public String getId() { return id; }
    public List<String> getLines() { return lines; }
}
