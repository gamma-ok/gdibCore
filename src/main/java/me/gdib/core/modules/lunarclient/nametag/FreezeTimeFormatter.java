package me.gdib.core.modules.lunarclient.nametag;

/** Formats elapsed freeze durations as h m s, m s, or s. */
public final class FreezeTimeFormatter {
	private FreezeTimeFormatter() {
	}

	public static String format(long elapsedMillis) {
		long totalSeconds = Math.max(0L, elapsedMillis) / 1000L;
		long hours = totalSeconds / 3600L;
		long minutes = (totalSeconds % 3600L) / 60L;
		long seconds = totalSeconds % 60L;

		if (hours > 0L) {
			return hours + "h " + minutes + "m " + seconds + "s";
		}
		if (minutes > 0L) {
			return minutes + "m " + seconds + "s";
		}
		return seconds + "s";
	}
}
