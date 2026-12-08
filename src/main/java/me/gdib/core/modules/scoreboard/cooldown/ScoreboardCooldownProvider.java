package me.gdib.core.modules.scoreboard.cooldown;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.entity.Player;

import me.gdib.core.modules.cooldowns.config.CooldownsConfig;
import me.gdib.core.modules.cooldowns.config.CooldownsConfig.CooldownDefinition;
import me.gdib.core.modules.cooldowns.model.CooldownInstance;
import me.gdib.core.modules.cooldowns.service.CooldownService;

/**
 * Read-only bridge from the Cooldowns timer engine to Scoreboard presentation.
 * It never starts, renews, or cancels timers.
 */
public final class ScoreboardCooldownProvider {

    public static final String SECTION_TOKEN = "<scoreboard-cooldowns>";
    public static final String ENTRIES_TOKEN = "<cooldown-entries>";

    private final CooldownService cooldownService;
    private final CooldownsConfig cooldownsConfig;
    private final List<String> sectionTemplate;

    public ScoreboardCooldownProvider(CooldownService cooldownService,
            CooldownsConfig cooldownsConfig, List<String> sectionTemplate) {
        this.cooldownService = Objects.requireNonNull(cooldownService, "CooldownService cannot be null");
        this.cooldownsConfig = Objects.requireNonNull(cooldownsConfig, "CooldownsConfig cannot be null");
        this.sectionTemplate = Collections.unmodifiableList(new ArrayList<>(
                Objects.requireNonNull(sectionTemplate, "Cooldown section template cannot be null")));
    }

    /**
     * Expands the section within the number of rows reserved by the renderer.
     * Timers that do not fit remain active in CooldownService; this only selects
     * the visible prefix of the presentation queue.
     */
    public List<String> getLines(Player player, int maxRows) {
        Objects.requireNonNull(player, "Player cannot be null");
        if (maxRows <= 0) return Collections.emptyList();

        List<CooldownInstance> active = new ArrayList<>(cooldownService.getActive(player.getUniqueId()));
        if (active.isEmpty()) return Collections.singletonList("");

        // Newest start/renewal first. A renewal receives a new sequence.
        active.sort(Comparator.comparingLong(CooldownInstance::getSequence).reversed());

        int templateRows = 0;
        boolean hasEntriesToken = false;
        for (String line : sectionTemplate) {
            if (line != null && ENTRIES_TOKEN.equalsIgnoreCase(line.trim())) {
                hasEntriesToken = true;
            } else {
                templateRows++;
            }
        }

        int entryCapacity = Math.max(0, maxRows - templateRows);
        if (entryCapacity == 0) return Collections.singletonList("");

        List<String> entries = new ArrayList<>();
        for (CooldownInstance instance : active) {
            CooldownDefinition definition = cooldownsConfig.getCooldown(instance.getCooldownId());
            if (definition == null || !definition.isEnabled()) continue;
            entries.add(definition.getDisplay().replace("{time}",
                    Long.toString(instance.getRemainingSeconds())));
            if (entries.size() >= entryCapacity) break;
        }
        if (entries.isEmpty()) return Collections.singletonList("");

        List<String> expanded = new ArrayList<>();
        boolean inserted = false;
        for (String line : sectionTemplate) {
            if (line != null && ENTRIES_TOKEN.equalsIgnoreCase(line.trim())) {
                expanded.addAll(entries);
                inserted = true;
            } else {
                expanded.add(line == null ? "" : line);
            }
        }
        if (!hasEntriesToken || !inserted) expanded.addAll(entries);

        if (expanded.size() > maxRows) {
            expanded = new ArrayList<>(expanded.subList(0, maxRows));
        }
        return Collections.unmodifiableList(expanded);
    }

    /** Compatibility overload for callers without a row budget. */
    public List<String> getLines(Player player) {
        return getLines(player, 15);
    }

    public boolean hasActive(Player player) {
        return player != null && !cooldownService.getActive(player.getUniqueId()).isEmpty();
    }
}
