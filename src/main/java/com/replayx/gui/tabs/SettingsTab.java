package com.replayx.gui.tabs;

import com.replayx.compat.IrisBridge;
import com.replayx.config.ModConfig;
import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayXUi;
import com.replayx.gui.ThemeColors;
import com.replayx.gui.UiDrawHelper;
import com.replayx.recording.RecordingManager;
import com.replayx.recording.ReplayStorage;
import com.replayx.render.VideoRenderSettings;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.nio.file.Path;
import java.util.List;

/** Section 5 — Recording performance, playback defaults, Iris shader integration and storage. */
public final class SettingsTab implements TabPanel {
	private static final double[] SPEEDS = {0.25, 0.5, 1.0, 1.5, 2.0, 4.0};

	@Override
	public String id() { return "SETTINGS"; }

	@Override
	public void render(ReplayXUi ui, GuiGraphicsExtractor g, double vmx, double vmy, float partialTick) {
		ModConfig cfg = ModConfig.get();
		Path recordings = ReplayStorage.getRecordingsRoot(ui.mc.gameDirectory.toPath());
		Path renders = VideoRenderSettings.resolveOutputDirectory(ui.mc.gameDirectory.toPath(), cfg.outputDirectory);

		// Card A — recording & performance
		UiDrawHelper.drawGlowPanel(g, 10, 82, 580, 82, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 87, 560, "Recording & Low-End Optimization");
		ui.toggle(g, "Mod Enabled", 20, 100, 130, 20, cfg.enabled, vmx, vmy);
		ui.toggle(g, "Auto-Record", 156, 100, 130, 20, cfg.autoRecord, vmx, vmy);
		ui.stepper(g, "Record Radius", cfg.recordingDistance, ModConfig.MIN_DISTANCE, ModConfig.MAX_DISTANCE,
				292, 100, 288, 20, vmx, vmy);
		ui.stepper(g, "Gameplay View", cfg.gameplayRenderDistance, ModConfig.MIN_DISTANCE, ModConfig.MAX_DISTANCE,
				20, 124, 180, 20, vmx, vmy);
		ui.stepper(g, "Queued Chunks", cfg.maxQueuedChunks, 16, 256, 206, 124, 180, 20, vmx, vmy);
		ui.stepper(g, "Tracked Entities", cfg.maxTrackedEntities, 16, 256, 392, 124, 188, 20, vmx, vmy);
		ui.text(g, "Lower gameplay view + higher record radius = smooth FPS with full 32-chunk replays.",
				20, 150, 0.75f, ThemeColors.TEXT_SECONDARY, false);
		ui.button(g, "Apply View", 460, 145, 120, 17, vmx, vmy, ReplayXUi.Style.NORMAL);

		// Card B — defaults
		UiDrawHelper.drawGlowPanel(g, 10, 168, 580, 60, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 172, 560, "Playback & Render Defaults");
		ui.cycle(g, "Playback Speed", speedLabel(cfg.playbackSpeed), 20, 186, 180, 20, vmx, vmy);
		ui.cycle(g, "Resolution", cfg.renderResolution, 206, 186, 180, 20, vmx, vmy);
		ui.cycle(g, "Render FPS", cfg.renderFps + " FPS", 392, 186, 188, 20, vmx, vmy);
		ui.toggle(g, "Low-Memory Mode", 20, 206, 180, 20, cfg.lowMemoryMode, vmx, vmy);
		ui.toggle(g, "Require Shaders", 206, 206, 180, 20, cfg.requireShadersForRender, vmx, vmy);
		ui.button(g, "Save Settings", 392, 206, 188, 20, vmx, vmy, ReplayXUi.Style.PRIMARY);

		// Card C — shaders
		UiDrawHelper.drawGlowPanel(g, 10, 232, 580, 66, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, IrisBridge.isShaderPackInUse());
		ui.section(g, 20, 236, 560, "Shaders & Resource Packs");
		ui.text(g, "Iris: " + IrisBridge.statusSummary(), 20, 252, 0.78f,
				IrisBridge.isShaderPackInUse() ? 0xFF9BFFC4 : ThemeColors.TEXT_SECONDARY, false);
		List<String> packs = IrisBridge.getActiveResourcePacks();
		String rp = packs.isEmpty() ? "vanilla" : String.join(", ", packs.subList(0, Math.min(3, packs.size())));
		ui.text(g, "Resource packs: " + rp + (packs.size() > 3 ? " ..." : ""), 300, 252, 0.74f,
				ThemeColors.TEXT_SECONDARY, false);
		ui.button(g, "Iris Shader Screen", 20, 268, 140, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, "Reload Shaders", 166, 268, 120, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "shaderpacks/", 292, 268, 140, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Open Renders", 438, 268, 142, 22, vmx, vmy, ReplayXUi.Style.NORMAL);

		// Card D — storage & architecture note
		UiDrawHelper.drawGlowPanel(g, 10, 302, 580, 46, 5,
				ThemeColors.ABOUT_BG, 0xEE0D091B, ThemeColors.ROW_BORDER, false);
		ui.text(g, "Recordings: " + recordings + " - Free " + VideoRenderSettings.formatUsableSpace(recordings),
				20, 307, 0.72f, ThemeColors.TEXT_HINT, false);
		ui.text(g, "ReplayX 1.0 - Minecraft 26.2 / Fabric - Iris shaders captured from the real Blaze3D pipeline + JCodec/FFmpeg MP4",
				20, 321, 0.70f, ThemeColors.TEXT_SECONDARY, false);
		ui.text(g, "Effective render chunks: " + (cfg.lowMemoryMode ? "8 (Low-Mem)" : "Quality-capped"),
				20, 334, 0.68f, ThemeColors.TEXT_SECONDARY, false);
		ui.button(g, "Open Folder", 460, 324, 120, 20, vmx, vmy, ReplayXUi.Style.NORMAL);
	}

	@Override
	public boolean click(ReplayXUi ui, double vmx, double vmy, int button) {
		if (button != 0) return false;
		ReplayXScreen screen = ui.screen;
		ModConfig cfg = ModConfig.get();

		if (ui.hit(vmx, vmy, 20, 100, 130, 20)) { cfg.enabled = !cfg.enabled; return save(cfg, screen, "Mod " + (cfg.enabled ? "enabled" : "disabled")); }
		if (ui.hit(vmx, vmy, 156, 100, 130, 20)) { cfg.autoRecord = !cfg.autoRecord; return save(cfg, screen, "Auto-Record " + (cfg.autoRecord ? "ON" : "OFF")); }
		if (ui.hitStepperLeft(292, 288, vmx, vmy, 100, 20)) { cfg.recordingDistance = Math.max(ModConfig.MIN_DISTANCE, cfg.recordingDistance - 2); return save(cfg, screen, "Record radius: " + cfg.recordingDistance); }
		if (ui.hitStepperRight(292, 288, vmx, vmy, 100, 20)) { cfg.recordingDistance = Math.min(ModConfig.MAX_DISTANCE, cfg.recordingDistance + 2); return save(cfg, screen, "Record radius: " + cfg.recordingDistance); }
		if (ui.hitStepperLeft(20, 180, vmx, vmy, 124, 20)) { cfg.gameplayRenderDistance = Math.max(ModConfig.MIN_DISTANCE, cfg.gameplayRenderDistance - 1); com.replayx.recording.RecordingManager.get().applyGameplayRenderDistanceNow(); return save(cfg, screen, "Gameplay view: " + cfg.gameplayRenderDistance); }
		if (ui.hitStepperRight(20, 180, vmx, vmy, 124, 20)) { cfg.gameplayRenderDistance = Math.min(ModConfig.MAX_DISTANCE, cfg.gameplayRenderDistance + 1); com.replayx.recording.RecordingManager.get().applyGameplayRenderDistanceNow(); return save(cfg, screen, "Gameplay view: " + cfg.gameplayRenderDistance); }
		if (ui.hitStepperLeft(206, 180, vmx, vmy, 124, 20)) { cfg.maxQueuedChunks = Math.max(16, cfg.maxQueuedChunks - 16); return save(cfg, screen, "Queued chunks: " + cfg.maxQueuedChunks); }
		if (ui.hitStepperRight(206, 180, vmx, vmy, 124, 20)) { cfg.maxQueuedChunks = Math.min(256, cfg.maxQueuedChunks + 16); return save(cfg, screen, "Queued chunks: " + cfg.maxQueuedChunks); }
		if (ui.hitStepperLeft(392, 188, vmx, vmy, 124, 20)) { cfg.maxTrackedEntities = Math.max(16, cfg.maxTrackedEntities - 16); return save(cfg, screen, "Tracked entities: " + cfg.maxTrackedEntities); }
		if (ui.hitStepperRight(392, 188, vmx, vmy, 124, 20)) { cfg.maxTrackedEntities = Math.min(256, cfg.maxTrackedEntities + 16); return save(cfg, screen, "Tracked entities: " + cfg.maxTrackedEntities); }
		if (ui.hit(vmx, vmy, 460, 145, 120, 17)) {
			com.replayx.recording.RecordingManager.get().applyGameplayRenderDistanceNow();
			return save(cfg, screen, "Applied " + cfg.gameplayRenderDistance + "ch gameplay view");
		}

		if (ui.hit(vmx, vmy, 20, 186, 180, 20)) {
			for (double s : SPEEDS) {
				if (s > cfg.playbackSpeed + 0.01) { cfg.playbackSpeed = s; return save(cfg, screen, "Default speed: " + s + "x"); }
			}
			cfg.playbackSpeed = SPEEDS[0];
			return save(cfg, screen, "Default speed: " + cfg.playbackSpeed + "x");
		}
		if (ui.hit(vmx, vmy, 206, 186, 180, 20)) {
			String[] res = {"720p", "1080p", "1440p", "Custom"};
			for (int i = 0; i < res.length; i++) {
				if (res[i].equalsIgnoreCase(cfg.renderResolution)) {
					cfg.renderResolution = res[(i + 1) % res.length];
					return save(cfg, screen, "Default resolution: " + cfg.renderResolution);
				}
			}
			cfg.renderResolution = "720p";
			return save(cfg, screen, "Default resolution: 720p");
		}
		if (ui.hit(vmx, vmy, 392, 186, 188, 20)) {
			cfg.renderFps = cfg.renderFps == 30 ? 60 : (cfg.renderFps == 60 ? 120 : 30);
			return save(cfg, screen, "Default render FPS: " + cfg.renderFps);
		}
		if (ui.hit(vmx, vmy, 20, 206, 180, 20)) {
			cfg.lowMemoryMode = !cfg.lowMemoryMode;
			return save(cfg, screen, "Low-Memory Mode " + (cfg.lowMemoryMode ? "ON" : "OFF"));
		}
		if (ui.hit(vmx, vmy, 206, 206, 180, 20)) {
			cfg.requireShadersForRender = !cfg.requireShadersForRender;
			return save(cfg, screen, "Require Shaders " + (cfg.requireShadersForRender ? "ON" : "OFF"));
		}
		if (ui.hit(vmx, vmy, 392, 206, 188, 20)) {
			return save(cfg, screen, "Settings saved");
		}

		if (ui.hit(vmx, vmy, 20, 268, 140, 22)) {
			if (!IrisBridge.openShaderPackScreen(screen)) {
				screen.showNotice("Install Iris Shaders to open its shader pack screen", ThemeColors.STOP_BTN_BORDER);
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 166, 268, 120, 22)) {
			if (IrisBridge.reloadShaders()) {
				screen.showNotice("Iris shaders reloaded");
			} else {
				screen.showNotice("Iris not installed or reload unavailable", ThemeColors.STOP_BTN_BORDER);
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 292, 268, 140, 22)) {
			ReplayXUi.openPath(ui.mc.gameDirectory.toPath().resolve("shaderpacks"));
			screen.showNotice("Opened shaderpacks folder");
			return true;
		}
		if (ui.hit(vmx, vmy, 438, 268, 142, 22)) {
			ReplayXUi.openPath(VideoRenderSettings.resolveOutputDirectory(
					ui.mc.gameDirectory.toPath(), cfg.outputDirectory));
			screen.showNotice("Opened renders folder");
			return true;
		}
		if (ui.hit(vmx, vmy, 460, 324, 120, 20)) {
			ReplayXUi.openPath(ReplayStorage.getRecordingsRoot(ui.mc.gameDirectory.toPath()));
			screen.showNotice("Opened recordings folder");
			return true;
		}
		return false;
	}

	private static boolean save(ModConfig cfg, ReplayXScreen screen, String message) {
		cfg.save();
		screen.showNotice(message);
		return true;
	}

	private static String speedLabel(double s) {
		return String.format("%.2g", s) + "x";
	}
}
