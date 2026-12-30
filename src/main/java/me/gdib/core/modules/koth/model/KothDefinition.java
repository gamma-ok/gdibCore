package me.gdib.core.modules.koth.model;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/** Persistent definition of one independently configurable KoTH arena. */
public final class KothDefinition {
	private final int id;
	private String name;
	private boolean enabled;
	private String worldName;
	private Location point1, point2;
	private int captureSeconds, maxDurationSeconds;
	private final int defaultCaptureSeconds, defaultMaxDurationSeconds;
	private File file;
	private final FileConfiguration yaml;

	public KothDefinition(int id, String name, File file, FileConfiguration yaml, int defaultCaptureSeconds,
			int defaultMaxDurationSeconds) {
		this.id = id;
		this.defaultCaptureSeconds = Math.max(1, defaultCaptureSeconds);
		this.defaultMaxDurationSeconds = Math.max(this.defaultCaptureSeconds, defaultMaxDurationSeconds);
		this.name = name;
		this.file = file;
		this.yaml = yaml;
		reloadFromYaml();
	}

	private void reloadFromYaml() {
		name = yaml.getString("name", "KoTH-" + id);
		enabled = yaml.getBoolean("enabled", false);
		worldName = yaml.getString("region.world", "");
		point1 = readPoint("region.point-1");
		point2 = readPoint("region.point-2");
		captureSeconds = Math.max(1, yaml.getInt("capture.duration", 180));
		maxDurationSeconds = Math.max(captureSeconds, yaml.getInt("capture.max-duration", 1800));

		// Defaults belong to the module configuration, never to an individual arena
		// file.
		boolean legacyDefaults = yaml.contains("capture.default-duration")
				|| yaml.contains("capture.default-max-duration");
		if (legacyDefaults) {
			yaml.set("capture.default-duration", null);
			yaml.set("capture.default-max-duration", null);
			save();
		}
	}

	private Location readPoint(String path) {
		if (!yaml.contains(path + ".x") || worldName == null || worldName.isEmpty())
			return null;
		World world = org.bukkit.Bukkit.getWorld(worldName);
		if (world == null)
			return null;
		return new Location(world, yaml.getDouble(path + ".x"), yaml.getDouble(path + ".y"),
				yaml.getDouble(path + ".z"));
	}

	public void setRegion(Location a, Location b) {
		if (a == null || b == null || a.getWorld() == null || b.getWorld() == null
				|| !a.getWorld().equals(b.getWorld()))
			throw new IllegalArgumentException("Region points must be in the same world");
		worldName = a.getWorld().getName();
		point1 = a.clone();
		point2 = b.clone();
		yaml.set("region.world", worldName);
		writePoint("region.point-1", a);
		writePoint("region.point-2", b);
		save();
	}

	private void writePoint(String path, Location p) {
		yaml.set(path + ".x", p.getBlockX());
		yaml.set(path + ".y", p.getBlockY());
		yaml.set(path + ".z", p.getBlockZ());
	}

	public boolean contains(Location location) {
		if (location == null || location.getWorld() == null || point1 == null || point2 == null
				|| !location.getWorld().getName().equalsIgnoreCase(worldName))
			return false;
		return location.getBlockX() >= Math.min(point1.getBlockX(), point2.getBlockX())
				&& location.getBlockX() <= Math.max(point1.getBlockX(), point2.getBlockX())
				&& location.getBlockY() >= Math.min(point1.getBlockY(), point2.getBlockY())
				&& location.getBlockY() <= Math.max(point1.getBlockY(), point2.getBlockY())
				&& location.getBlockZ() >= Math.min(point1.getBlockZ(), point2.getBlockZ())
				&& location.getBlockZ() <= Math.max(point1.getBlockZ(), point2.getBlockZ());
	}

	public Location getCenter() {
		if (point1 == null || point2 == null)
			return null;
		return new Location(point1.getWorld(), (point1.getBlockX() + point2.getBlockX()) / 2.0,
				(point1.getBlockY() + point2.getBlockY()) / 2.0, (point1.getBlockZ() + point2.getBlockZ()) / 2.0);
	}

	/** Horizontal center of the region, one block above its lower Y boundary. */
	public Location getWaypointLocation() {
		if (point1 == null || point2 == null)
			return null;
		return new Location(point1.getWorld(), (point1.getBlockX() + point2.getBlockX()) / 2.0,
				Math.min(point1.getBlockY(), point2.getBlockY()) + 1.0,
				(point1.getBlockZ() + point2.getBlockZ()) / 2.0);
	}

	public void setEnabled(boolean value) {
		enabled = value;
		yaml.set("enabled", value);
		save();
	}

	public void setName(String value) {
		name = value;
		yaml.set("name", value);
		save();
	}

	public void rename(String value, File destination) {
		if (value == null || destination == null)
			throw new IllegalArgumentException("Invalid KoTH rename.");
		File previous = file;
		yaml.set("name", value);
		try {
			yaml.save(destination);
			if (!previous.equals(destination) && previous.exists() && !previous.delete()) {
				destination.delete();
				yaml.set("name", name);
				throw new IllegalStateException("Could not rename KoTH file.");
			}
			file = destination;
			name = value;
		} catch (IOException exception) {
			yaml.set("name", name);
			throw new IllegalStateException("Could not rename KoTH file.", exception);
		}
	}

	public void setTimes(int capture, int max) {
		if (capture < 1 || max < capture)
			throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
		captureSeconds = capture;
		maxDurationSeconds = max;
		yaml.set("capture.duration", capture);
		yaml.set("capture.max-duration", max);
		save();
	}

	public void setCaptureSeconds(int value) {
		if (value < 1 || value > maxDurationSeconds)
			throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
		captureSeconds = value;
		yaml.set("capture.duration", value);
		save();
	}

	public void setMaxDurationSeconds(int value) {
		if (value < captureSeconds)
			throw new IllegalArgumentException("Maximum duration must be greater than or equal to capture duration.");
		maxDurationSeconds = value;
		yaml.set("capture.max-duration", value);
		save();
	}

	public double getCustomClanPoints() {
		return yaml.contains("rewards.clan-points") ? yaml.getDouble("rewards.clan-points") : Double.NaN;
	}

	public boolean hasCustomClanPoints() {
		return yaml.contains("rewards.clan-points");
	}

	public void setCustomClanPoints(double points) {
		if (Double.isNaN(points) || Double.isInfinite(points) || points < 0.0)
			throw new IllegalArgumentException("Invalid KoTH points.");
		yaml.set("rewards.clan-points", points);
		save();
	}

	public void resetCustomClanPoints() {
		yaml.set("rewards.clan-points", null);
		save();
	}

	public void save() {
		try {
			yaml.save(file);
		} catch (IOException e) {
			throw new IllegalStateException("Could not save KoTH " + name, e);
		}
	}

	public int getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public int getCaptureSeconds() {
		return captureSeconds;
	}

	public int getMaxDurationSeconds() {
		return maxDurationSeconds;
	}

	public int getDefaultCaptureSeconds() {
		return defaultCaptureSeconds;
	}

	public int getDefaultMaxDurationSeconds() {
		return defaultMaxDurationSeconds;
	}

	public String getWorldName() {
		return worldName;
	}

	public File getFile() {
		return file;
	}

	public FileConfiguration getYaml() {
		return yaml;
	}

	public boolean hasRegion() {
		return point1 != null && point2 != null;
	}

	public Location getPoint1() {
		return point1 == null ? null : point1.clone();
	}

	public Location getPoint2() {
		return point2 == null ? null : point2.clone();
	}

	public String getSafeName() {
		return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-");
	}
}
