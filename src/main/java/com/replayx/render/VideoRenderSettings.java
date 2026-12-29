package com.replayx.render;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * All user-configurable settings for the ReplayX Cinematic Rendering Studio.
 * Resolution is applied to Minecraft's real Blaze3D render target (so Iris shaders
 * render natively at that resolution) before frames are captured and encoded.
 */
public final class VideoRenderSettings {
	public enum Resolution {
		R_720P("720p", 1280, 720),
		R_1080P("1080p", 1920, 1080),
		R_1440P("1440p", 2560, 1440),
		CUSTOM("Custom", 1280, 720);

		public final String label;
		public final int width;
		public final int height;

		Resolution(String label, int width, int height) {
			this.label = label;
			this.width = width;
			this.height = height;
		}

		public static Resolution fromLabel(String label) {
			for (Resolution r : values()) {
				if (r.label.equalsIgnoreCase(label)) return r;
			}
			return R_720P;
		}

		public Resolution next() {
			Resolution[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum Quality {
		LOW("Low", 28, "veryfast", 2500, 8),
		MEDIUM("Medium", 23, "faster", 5000, 12),
		HIGH("High", 19, "fast", 9000, 16),
		ULTRA("Ultra", 15, "medium", 16000, 24);

		public final String label;
		public final int ffmpegCrf;
		public final String ffmpegPreset;
		public final int targetKbps;
		/** Maximum chunk render distance used while rendering at this quality. */
		public final int maxRenderDistance;

		Quality(String label, int ffmpegCrf, String ffmpegPreset, int targetKbps, int maxRenderDistance) {
			this.label = label;
			this.ffmpegCrf = ffmpegCrf;
			this.ffmpegPreset = ffmpegPreset;
			this.targetKbps = targetKbps;
			this.maxRenderDistance = maxRenderDistance;
		}

		public static Quality fromName(String name) {
			for (Quality q : values()) {
				if (q.name().equalsIgnoreCase(name) || q.label.equalsIgnoreCase(name)) return q;
			}
			return HIGH;
		}

		public Quality next() {
			Quality[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public enum EncoderMode {
		AUTO("Auto"),
		FFMPEG("FFmpeg"),
		BUILTIN("Built-in H.264");

		public final String label;

		EncoderMode(String label) {
			this.label = label;
		}

		public static EncoderMode fromName(String name) {
			for (EncoderMode m : values()) {
				if (m.name().equalsIgnoreCase(name) || m.label.equalsIgnoreCase(name)) return m;
			}
			return AUTO;
		}

		public EncoderMode next() {
			EncoderMode[] vals = values();
			return vals[(ordinal() + 1) % vals.length];
		}
	}

	public static final int[] FPS_OPTIONS = {30, 60, 120};
	public static final double[] SPEED_OPTIONS = {0.5, 1.0, 2.0, 4.0};
	public static final int MIN_CUSTOM_DIM = 320;
	public static final int MAX_CUSTOM_DIM = 3840;

	public Resolution resolution = Resolution.R_720P;
	public int customWidth = 1280;
	public int customHeight = 720;
	public int fps = 30;
	public double videoSpeed = 1.0;
	public Quality quality = Quality.HIGH;
	public EncoderMode encoderMode = EncoderMode.AUTO;
	public int renderDistance = 16;
	public boolean useCinematicCamera = true;
	public boolean lowMemoryMode = false;
	public boolean requireShaders = false;
	public String outputDirectory = "";
	public String customFfmpegPath = "";

	/** Effective output width/height in pixels (even dimensions required by H.264). */
	public int effectiveWidth() {
		int w = (resolution == Resolution.CUSTOM ? customWidth : resolution.width) & ~1;
		return Math.max(MIN_CUSTOM_DIM & ~1, Math.min(MAX_CUSTOM_DIM & ~1, w));
	}

	public int effectiveHeight() {
		int h = (resolution == Resolution.CUSTOM ? customHeight : resolution.height) & ~1;
		return Math.max(MIN_CUSTOM_DIM & ~1, Math.min(MAX_CUSTOM_DIM & ~1, h));
	}

	/** Limits chunk workload on low-end devices without changing the selected output resolution. */
	public int effectiveRenderDistance() {
		int cap = lowMemoryMode ? 8 : quality.maxRenderDistance;
		return Math.max(2, Math.min(cap, Math.min(32, renderDistance)));
	}

	public static Path getRendersRoot(Path gameDir) {
		Path dir = gameDir.resolve("replayx").resolve("renders");
		try {
			Files.createDirectories(dir);
		} catch (IOException ignored) {
		}
		return dir;
	}

	public static Path resolveOutputDirectory(Path gameDir, String configured) {
		if (configured == null || configured.isBlank()) return getRendersRoot(gameDir);
		Path p = Path.of(configured.trim());
		if (!p.isAbsolute()) p = gameDir.resolve(p);
		try {
			Files.createDirectories(p);
			return p;
		} catch (IOException e) {
			return getRendersRoot(gameDir);
		}
	}

	public static String formatUsableSpace(Path path) {
		try {
			Files.createDirectories(path);
			FileStore store = Files.getFileStore(path);
			return formatBytes(store.getUsableSpace());
		} catch (Exception e) {
			try {
				return formatBytes(path.toFile().getUsableSpace());
			} catch (Exception ignored) {
				return "Unknown";
			}
		}
	}

	public static String formatBytes(long bytes) {
		if (bytes <= 0L) return "0 MB";
		double mb = bytes / (1024.0 * 1024.0);
		if (mb >= 1024.0) return String.format("%.1f GB", mb / 1024.0);
		return String.format("%.0f MB", mb);
	}
}
