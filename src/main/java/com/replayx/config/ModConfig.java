package com.replayx.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ModConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("replayx.json");

	public static final int MIN_DISTANCE = 2;
	public static final int MAX_DISTANCE = 32;

	// Core recording options
	public boolean enabled = true;
	public int recordingDistance = 32;
	public int gameplayRenderDistance = 2;
	public boolean autoRecord = false;
	public int maxQueuedChunks = 96;
	public int maxTrackedEntities = 128;

	// Render studio options
	public String renderResolution = "720p";  // 720p, 1080p, 1440p, Custom
	public int customWidth = 1280;
	public int customHeight = 720;
	public int renderFps = 30;                // 30, 60, 120
	public double renderVideoSpeed = 1.0;     // 0.5, 1.0, 2.0, 4.0
	public String renderQuality = "HIGH";     // LOW, MEDIUM, HIGH, ULTRA
	public String renderEncoder = "AUTO";     // AUTO, FFMPEG, BUILTIN
	public int renderDistance = 16;
	public boolean cinematicCameraInRender = true;
	public boolean lowMemoryMode = false;
	public boolean requireShadersForRender = false;
	public String outputDirectory = "";
	public String ffmpegPath = "";
	public double playbackSpeed = 1.0;
	public String lastSelectedReplayId = "";
	public String selectedTab = "RECORDINGS";

	private static ModConfig instance;
	/** Incremented on every save so open UI tabs can stay in sync with config changes. */
	public transient long revision = 0L;

	public static ModConfig get() {
		if (instance == null) instance = load();
		return instance;
	}

	public static ModConfig load() {
		if (Files.exists(CONFIG_PATH)) {
			try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
				ModConfig cfg = GSON.fromJson(reader, ModConfig.class);
				if (cfg != null) {
					cfg.clamp();
					return cfg;
				}
			} catch (Exception e) {
				LOGGER.warn("Failed to load replayx.json, using defaults", e);
			}
		}
		ModConfig cfg = new ModConfig();
		cfg.save();
		return cfg;
	}

	public void clamp() {
		if (recordingDistance < MIN_DISTANCE) recordingDistance = MIN_DISTANCE;
		if (recordingDistance > MAX_DISTANCE) recordingDistance = MAX_DISTANCE;
		if (gameplayRenderDistance < MIN_DISTANCE) gameplayRenderDistance = MIN_DISTANCE;
		if (gameplayRenderDistance > MAX_DISTANCE) gameplayRenderDistance = MAX_DISTANCE;
		if (maxQueuedChunks < 16) maxQueuedChunks = 16;
		if (maxQueuedChunks > 256) maxQueuedChunks = 256;
		if (maxTrackedEntities < 16) maxTrackedEntities = 16;
		if (maxTrackedEntities > 256) maxTrackedEntities = 256;
		if (renderFps != 30 && renderFps != 60 && renderFps != 120) renderFps = 30;
		if (renderVideoSpeed < 0.25 || renderVideoSpeed > 4.0) renderVideoSpeed = 1.0;
		if (renderResolution == null || (!renderResolution.equals("720p")
				&& !renderResolution.equals("1080p")
				&& !renderResolution.equals("1440p")
				&& !renderResolution.equals("Custom"))) {
			renderResolution = "720p";
		}
		customWidth = Math.max(320, Math.min(3840, customWidth & ~1));
		customHeight = Math.max(320, Math.min(3840, customHeight & ~1));
		if (renderQuality == null) renderQuality = "HIGH";
		if (renderEncoder == null) renderEncoder = "AUTO";
		if (ffmpegPath == null) ffmpegPath = "";
		if (outputDirectory == null) outputDirectory = "";
		if (lastSelectedReplayId == null) lastSelectedReplayId = "";
		if (selectedTab == null) selectedTab = "RECORDINGS";
		if (playbackSpeed < 0.25 || playbackSpeed > 4.0) playbackSpeed = 1.0;
	}

	public void save() {
		clamp();
		revision++;
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			LOGGER.error("Failed to save replayx.json", e);
		}
	}
}
