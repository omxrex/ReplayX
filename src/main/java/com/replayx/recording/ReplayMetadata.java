package com.replayx.recording;

public final class ReplayMetadata {
	public static final int FORMAT_VERSION = 1;

	public String id;
	public String name;
	public String dimension;
	public long createdAtMs;
	public int durationTicks;
	public int recordedChunksCount;
	public int maxCapturedRadius;
	public int serverViewDistanceLimit;
	public int recordingDistance;
	public int gameplayRenderDistance;
	public long totalBytes;
	public int minY;
	public int height;
	public double startX;
	public double startY;
	public double startZ;
	public float startYaw;
	public float startPitch;
	public boolean singleplayer;
	public int formatVersion = FORMAT_VERSION;

	public String formattedStorage() {
		if (totalBytes <= 0L) {
			return "0.0 MB";
		}
		if (totalBytes < 1024L * 1024L) {
			double kb = totalBytes / 1024.0;
			if (kb >= 100.0) {
				return String.format("%.1f MB", totalBytes / (1024.0 * 1024.0));
			}
			return String.format("%.1f KB", kb);
		}
		return String.format("%.1f MB", totalBytes / (1024.0 * 1024.0));
	}

	public String formattedDuration() {
		int totalSeconds = Math.max(0, durationTicks / 20);
		int mins = totalSeconds / 60;
		int secs = totalSeconds % 60;
		if (mins >= 60) {
			int hrs = mins / 60;
			mins = mins % 60;
			return String.format("%d:%02d:%02d", hrs, mins, secs);
		}
		return String.format("%d:%02d", mins, secs);
	}
}
