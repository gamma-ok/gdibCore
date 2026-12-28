package me.gdib.core.modules.koth.service;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import me.gdib.core.modules.koth.model.KothDefinition;

/** Persistent weekly/daily schedules. Missed occurrences are intentionally skipped. */
public final class KothScheduleManager {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final KothManager koths;
    private final File file;
    private final File idsFile;
    private final YamlConfiguration yaml;
    private final Map<Integer, Schedule> schedules = new LinkedHashMap<>();
    private int nextId = 1;

    public KothScheduleManager(KothManager koths, File dataFolder) {
        this.koths = koths;
        File directory = new File(dataFolder, "modules/koth");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("Could not create KoTH configuration directory.");
        }
        file = new File(directory, "schedules.yml");
        idsFile = new File(dataFolder, "data/koth-ids.yml");
        yaml = YamlConfiguration.loadConfiguration(file);
        if (!yaml.contains("schedules")) yaml.createSection("schedules");
        if (!file.exists()) saveFile();
        YamlConfiguration ids = YamlConfiguration.loadConfiguration(idsFile);
        nextId = Math.max(1, ids.getInt("ids.next-schedule-id", 1));
        load();
    }

    private void load() {
        ConfigurationSection section = yaml.getConfigurationSection("schedules");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) continue;
                int id = entry.getInt("id", -1);
                int kothId = entry.getInt("koth-id", -1);
                String day = entry.getString("day");
                String time = entry.getString("time");
                int captureSeconds = entry.getInt("capture-duration", 0);
                int maxDurationSeconds = entry.getInt("max-duration", 0);
                if (id < 1 || koths.get(kothId) == null || !validDay(day) || !validTime(time)
                        || (captureSeconds == 0) != (maxDurationSeconds == 0)
                        || captureSeconds < 0 || maxDurationSeconds < 0
                        || (captureSeconds > 0 && maxDurationSeconds < captureSeconds)
                        || schedules.containsKey(id)) continue;
                Schedule schedule = new Schedule(id, kothId, day.toUpperCase(Locale.ROOT), time, captureSeconds, maxDurationSeconds);
                boolean duplicate = schedules.values().stream().anyMatch(existing -> existing.kothId == kothId
                        && existing.day.equals(schedule.day) && existing.time.equals(schedule.time));
                if (!duplicate) schedules.put(id, schedule);
                nextId = Math.max(nextId, id + 1);
            }
        }
        saveCounter();
    }

    public Schedule create(String name, String day, String time) {
        return create(name, day, time, 0, 0);
    }

    public Schedule create(String name, String day, String time, int captureSeconds, int maxDurationSeconds) {
        KothDefinition koth = koths.getByName(name);
        if (koth == null) throw new IllegalArgumentException("Unknown KoTH.");
        String normalizedDay = day == null ? "" : day.toUpperCase(Locale.ROOT);
        if (!validDay(normalizedDay) || !validTime(time)) {
            throw new IllegalArgumentException("Invalid day or time. Use MONDAY-SUNDAY, DAILY and HH:MM.");
        }
        for (Schedule schedule : schedules.values()) {
            if (schedule.kothId == koth.getId() && schedule.day.equals(normalizedDay)
                    && schedule.time.equals(time)) {
                throw new IllegalArgumentException("This schedule already exists.");
            }
        }
        if ((captureSeconds == 0) != (maxDurationSeconds == 0) || captureSeconds < 0 || maxDurationSeconds < 0
                || (captureSeconds > 0 && maxDurationSeconds < captureSeconds))
            throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
        Schedule schedule = new Schedule(nextId++, koth.getId(), normalizedDay, time, captureSeconds, maxDurationSeconds);
        schedules.put(schedule.id, schedule);
        save(schedule);
        saveCounter();
        return schedule;
    }

    public Schedule edit(int id, String property, String value) {
        Schedule schedule = schedules.get(id);
        if (schedule == null) throw new IllegalArgumentException("Unknown schedule ID.");
        String key = property == null ? "" : property.toLowerCase(Locale.ROOT);
        String newDay = schedule.day;
        String newTime = schedule.time;
        int newCapture = schedule.captureSeconds;
        int newMaximum = schedule.maxDurationSeconds;
        try {
            switch (key) {
            case "day":
                newDay = value == null ? "" : value.toUpperCase(Locale.ROOT);
                if (!validDay(newDay)) throw new IllegalArgumentException("Invalid day or time. Use MONDAY-SUNDAY, DAILY and HH:MM.");
                break;
            case "time":
                newTime = value;
                if (!validTime(newTime)) throw new IllegalArgumentException("Invalid day or time. Use MONDAY-SUNDAY, DAILY and HH:MM.");
                break;
            case "capture":
                newCapture = Integer.parseInt(value);
                if (newCapture < 1) throw new IllegalArgumentException("Invalid KoTH duration.");
                if (newMaximum == 0) {
                    KothDefinition koth = koths.get(schedule.kothId);
                    newMaximum = koth == null ? 0 : koth.getMaxDurationSeconds();
                }
                if (newMaximum < newCapture)
                    throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
                break;
            case "maximum":
                newMaximum = Integer.parseInt(value);
                if (newMaximum < 1) throw new IllegalArgumentException("Invalid KoTH duration.");
                if (newCapture == 0) {
                    KothDefinition koth = koths.get(schedule.kothId);
                    newCapture = koth == null ? 0 : koth.getCaptureSeconds();
                }
                if (newMaximum < newCapture)
                    throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
                break;
            default:
                throw new IllegalArgumentException("Invalid schedule property.");
            }
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid KoTH duration.");
        }
        for (Schedule other : schedules.values()) {
            if (other.id != id && other.kothId == schedule.kothId
                    && other.day.equals(newDay) && other.time.equals(newTime))
                throw new IllegalArgumentException("This schedule already exists.");
        }
        if ((newCapture == 0) != (newMaximum == 0) || newCapture < 0 || newMaximum < 0
                || (newCapture > 0 && newMaximum < newCapture))
            throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
        schedule.day = newDay;
        schedule.time = newTime;
        schedule.captureSeconds = newCapture;
        schedule.maxDurationSeconds = newMaximum;
        schedule.nextRun = null;
        save(schedule);
        return schedule;
    }

    public boolean delete(int id) {
        Schedule schedule = schedules.remove(id);
        if (schedule == null) return false;
        yaml.set("schedules." + id, null);
        saveFile();
        return true;
    }

    public void deleteForKoth(int kothId) {
        for (Schedule schedule : new ArrayList<>(schedules.values())) {
            if (schedule.kothId == kothId) delete(schedule.id);
        }
    }

    public void checkDue(KothManager manager) {
        ZonedDateTime now = ZonedDateTime.now();
        for (Schedule schedule : new ArrayList<>(schedules.values())) {
            if (schedule.nextRun == null) schedule.nextRun = nextOccurrence(schedule, now);
            if (!now.isBefore(schedule.nextRun)) {
                if (!manager.isReadyForEvents()) continue;
                KothDefinition koth = koths.get(schedule.kothId);
                if (koth != null && koth.isEnabled() && koth.hasRegion() && !manager.isActive(koth.getId())) {
                    try {
                        manager.start(koth,
                                schedule.captureSeconds > 0 ? schedule.captureSeconds : koth.getCaptureSeconds(),
                                schedule.maxDurationSeconds > 0 ? schedule.maxDurationSeconds : koth.getMaxDurationSeconds());
                    } catch (RuntimeException ignored) {
                        // The scheduled occurrence is consumed once, even if the event cannot start.
                    }
                }
                schedule.nextRun = nextOccurrence(schedule, now.plusSeconds(1));
            }
        }
    }

    public List<Schedule> getAll() {
        List<Schedule> result = new ArrayList<>(schedules.values());
        result.sort(Comparator.comparing((Schedule schedule) -> schedule.day)
                .thenComparing(schedule -> schedule.time));
        return Collections.unmodifiableList(result);
    }

    public List<Schedule> getUpcoming() {
        Map<Integer, Schedule> nearestByKoth = new LinkedHashMap<>();
        ZonedDateTime now = ZonedDateTime.now();
        for (Schedule schedule : schedules.values()) {
            KothDefinition koth = koths.get(schedule.kothId);
            if (koth == null || !koth.isEnabled() || !koth.hasRegion()) continue;
            ZonedDateTime upcoming = nextOccurrence(schedule, now);
            // This is a read-only query: never mutate the scheduler's execution state.
            Schedule current = nearestByKoth.get(schedule.kothId);
            if (current == null || upcoming.isBefore(current.nextRun)) {
                Schedule snapshot = new Schedule(schedule.id, schedule.kothId, schedule.day, schedule.time, schedule.captureSeconds, schedule.maxDurationSeconds);
                snapshot.nextRun = upcoming;
                nearestByKoth.put(schedule.kothId, snapshot);
            }
        }
        List<Schedule> result = new ArrayList<>(nearestByKoth.values());
        result.sort(Comparator.comparing((Schedule schedule) -> schedule.nextRun));
        return Collections.unmodifiableList(result);
    }

    private ZonedDateTime nextOccurrence(Schedule schedule, ZonedDateTime now) {
        LocalTime time = LocalTime.parse(schedule.time, TIME);
        LocalDate date = now.toLocalDate();
        for (int offset = 0; offset <= 7; offset++) {
            LocalDate candidate = date.plusDays(offset);
            if (!schedule.day.equals("DAILY") && !candidate.getDayOfWeek().name().equals(schedule.day)) continue;
            ZonedDateTime result = ZonedDateTime.of(candidate, time, now.getZone());
            if (result.isAfter(now)) return result;
        }
        return ZonedDateTime.of(date.plusDays(7), time, now.getZone());
    }

    private boolean validDay(String day) {
        if (day == null) return false;
        if (day.equalsIgnoreCase("DAILY")) return true;
        try {
            DayOfWeek.valueOf(day.toUpperCase(Locale.ROOT));
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean validTime(String time) {
        if (time == null) return false;
        try {
            LocalTime.parse(time, TIME);
            return true;
        } catch (DateTimeParseException exception) {
            return false;
        }
    }

    private void save(Schedule schedule) {
        String path = "schedules." + schedule.id;
        yaml.set(path + ".id", schedule.id);
        yaml.set(path + ".koth-id", schedule.kothId);
        yaml.set(path + ".day", schedule.day);
        yaml.set(path + ".time", schedule.time);
        if (schedule.captureSeconds > 0) {
            yaml.set(path + ".capture-duration", schedule.captureSeconds);
            yaml.set(path + ".max-duration", schedule.maxDurationSeconds);
        } else {
            yaml.set(path + ".capture-duration", null);
            yaml.set(path + ".max-duration", null);
        }
        saveFile();
    }

    private void saveFile() {
        try {
            yaml.save(file);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not save KoTH schedules.", exception);
        }
    }

    private void saveCounter() {
        YamlConfiguration ids = YamlConfiguration.loadConfiguration(idsFile);
        ids.set("ids.next-schedule-id", nextId);
        try {
            ids.save(idsFile);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not save KoTH schedule ID counter.", exception);
        }
    }

    public static final class Schedule {
        public final int id;
        public final int kothId;
        public String day;
        public String time;
        public int captureSeconds;
        public int maxDurationSeconds;
        private ZonedDateTime nextRun;

        private Schedule(int id, int kothId, String day, String time, int captureSeconds, int maxDurationSeconds) {
            this.id = id;
            this.kothId = kothId;
            this.day = day;
            this.time = time;
            this.captureSeconds = captureSeconds;
            this.maxDurationSeconds = maxDurationSeconds;
        }

        public ZonedDateTime getNextRun() { return nextRun; }
    }
}
