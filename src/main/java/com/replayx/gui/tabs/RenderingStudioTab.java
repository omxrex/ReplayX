package com.replayx.gui.tabs;

import com.replayx.compat.IrisBridge;
import com.replayx.config.ModConfig;
import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayXUi;
import com.replayx.gui.ThemeColors;
import com.replayx.gui.UiDrawHelper;
import com.replayx.recording.ReplayStorage;
import com.replayx.render.VideoRenderManager;
import com.replayx.render.VideoRenderSettings;
import com.replayx.replay.CameraPath;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.nio.file.Path;
import java.util.List;

/** Section 4 — Cinematic MP4 rendering studio with real resolution, quality, speed, output and shader controls. */
public final class RenderingStudioTab implements TabPanel {
	private static final String OUTPUT_FIELD = "render.output";
	private final VideoRenderSettings settings = new VideoRenderSettings();
	private final StringBuilder outputBuf = new StringBuilder();
	private long loadedConfigRevision = -1L;

	@Override
	public String id() { return "RENDER_STUDIO"; }

	private void ensureConfig(ReplayXScreen screen) {
		ModConfig cfg = ModConfig.get();
		if (loadedConfigRevision == cfg.revision) return;
		loadedConfigRevision = cfg.revision;
		settings.resolution = VideoRenderSettings.Resolution.fromLabel(cfg.renderResolution);
		settings.customWidth = cfg.customWidth;
		settings.customHeight = cfg.customHeight;
		settings.fps = cfg.renderFps;
		settings.videoSpeed = cfg.renderVideoSpeed;
		settings.quality = VideoRenderSettings.Quality.fromName(cfg.renderQuality);
		settings.encoderMode = VideoRenderSettings.EncoderMode.fromName(cfg.renderEncoder);
		settings.renderDistance = cfg.renderDistance;
		settings.useCinematicCamera = cfg.cinematicCameraInRender;
		settings.lowMemoryMode = cfg.lowMemoryMode;
		settings.requireShaders = cfg.requireShadersForRender;
		settings.outputDirectory = cfg.outputDirectory != null ? cfg.outputDirectory : "";
		settings.customFfmpegPath = cfg.ffmpegPath != null ? cfg.ffmpegPath : "";
		if (!OUTPUT_FIELD.equals(screen.getFocusedTextField())) {
			outputBuf.setLength(0);
			outputBuf.append(settings.outputDirectory);
		}
	}

	private void persistConfig() {
		ModConfig cfg = ModConfig.get();
		cfg.renderResolution = settings.resolution.label;
		cfg.customWidth = settings.customWidth;
		cfg.customHeight = settings.customHeight;
		cfg.renderFps = settings.fps;
		cfg.renderVideoSpeed = settings.videoSpeed;
		cfg.renderQuality = settings.quality.name();
		cfg.renderEncoder = settings.encoderMode.name();
		cfg.renderDistance = settings.renderDistance;
		cfg.cinematicCameraInRender = settings.useCinematicCamera;
		cfg.lowMemoryMode = settings.lowMemoryMode;
		cfg.requireShadersForRender = settings.requireShaders;
		cfg.outputDirectory = settings.outputDirectory;
		cfg.save();
	}

	private static String speedLabel(double s) {
		return String.format("%.1fx", s);
	}

	@Override
	public void render(ReplayXUi ui, GuiGraphicsExtractor g, double vmx, double vmy, float partialTick) {
		ReplayXScreen screen = ui.screen;
		ensureConfig(screen);
		VideoRenderManager rm = VideoRenderManager.get();
		boolean busy = rm.isRendering();

		// --- Card A: engine status & progress ---
		UiDrawHelper.drawGlowPanel(g, 10, 82, 580, 46, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, busy);
		String stateLabel;
		int stateColor = ThemeColors.TEXT_PRIMARY;
		if (busy) {
			int pct = (int) (rm.getProgress() * 100.0f);
			stateLabel = rm.getStatusText() + " - " + pct + "%  (" + rm.getEncodedFrames()
					+ "/" + rm.getTotalFrames() + " frames) - ETA " + rm.getEtaFormatted();
			stateColor = ThemeColors.TITLE_LIGHT;
		} else if (rm.getState() == VideoRenderManager.State.DONE) {
			stateLabel = "Render Complete!  " + (rm.getOutputFile() != null ? rm.getOutputFile().getFileName() : "");
			stateColor = 0xFF9BFFC4;
		} else if (rm.getState() == VideoRenderManager.State.ERROR) {
			stateLabel = "Error: " + rm.getLastError();
			stateColor = 0xFFFF8AA8;
		} else {
			stateLabel = "Idle - " + settings.effectiveWidth() + "x" + settings.effectiveHeight()
					+ " @ " + settings.fps + "fps - " + settings.quality.label + " - "
					+ "Shaders: " + IrisBridge.statusSummary();
		}
		ui.text(g, stateLabel, 20, 88, 0.82f, stateColor, false);
		ui.progressBar(g, 20, 106, 410, 14, rm.getProgress());
		if (busy) {
			ui.textCentered(g, (int) (rm.getProgress() * 100) + "%", 20, 108, 410, 0.72f,
					ThemeColors.TEXT_PRIMARY, true);
		}
		ui.button(g, "Render MP4", 438, 86, 142, 20, vmx, vmy, ReplayXUi.Style.PRIMARY,
				!busy && hasReplay(screen));
		if (busy) {
			ui.button(g, rm.isPaused() ? "Resume" : "Pause", 438, 110, 66, 16, vmx, vmy, ReplayXUi.Style.NORMAL);
			ui.button(g, "Cancel", 510, 110, 70, 16, vmx, vmy, ReplayXUi.Style.DANGER);
		} else {
			ui.button(g, "Open Output", 438, 110, 70, 16, vmx, vmy, ReplayXUi.Style.NORMAL);
			ui.button(g, "Clear Status", 512, 110, 68, 16, vmx, vmy, ReplayXUi.Style.NORMAL);
		}

		// --- Card B: video settings ---
		UiDrawHelper.drawGlowPanel(g, 10, 132, 580, 116, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 137, 560, "Video Settings");
		ui.cycle(g, "Resolution", settings.resolution.label, 20, 152, 268, 20, vmx, vmy);
		ui.cycle(g, "Frame Rate", settings.fps + " FPS", 306, 152, 264, 20, vmx, vmy);
		ui.cycle(g, "Quality", settings.quality.label, 20, 176, 268, 20, vmx, vmy);
		ui.cycle(g, "Video Speed", speedLabel(settings.videoSpeed), 306, 176, 264, 20, vmx, vmy);
		ui.cycle(g, "Encoder", settings.encoderMode.label, 20, 200, 268, 20, vmx, vmy);
		ui.stepper(g, "Render Chunks", settings.renderDistance, 2, 32, 306, 200, 264, 20, vmx, vmy);
		ui.toggle(g, "Cinematic Camera", 20, 224, 130, 20, settings.useCinematicCamera, vmx, vmy);
		ui.toggle(g, "Low-Memory Mode", 156, 224, 132, 20, settings.lowMemoryMode, vmx, vmy);
		ui.toggle(g, "Require Shaders", 306, 224, 264, 20, settings.requireShaders, vmx, vmy);

		// --- Card C: custom resolution & output directory ---
		UiDrawHelper.drawGlowPanel(g, 10, 252, 580, 64, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 256, 560, "Custom Resolution & Output Folder");
		ui.stepper(g, "Width", settings.effectiveWidth(), VideoRenderSettings.MIN_CUSTOM_DIM,
				VideoRenderSettings.MAX_CUSTOM_DIM, 20, 270, 180, 21, vmx, vmy);
		ui.stepper(g, "Height", settings.effectiveHeight(), VideoRenderSettings.MIN_CUSTOM_DIM,
				VideoRenderSettings.MAX_CUSTOM_DIM, 206, 270, 180, 21, vmx, vmy);
		ui.button(g, "Open Renders", 396, 270, 174, 21, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.text(g, "Output:", 20, 299, 0.82f, ThemeColors.TEXT_PRIMARY, false);
		ui.textField(g, OUTPUT_FIELD, outputBuf.toString(), "Default: <gameDir>/replayx/renders",
				66, 291, 356, 20, ui.screen.getFocusedTextField().equals(OUTPUT_FIELD), vmx, vmy);
		ui.button(g, "Apply", 428, 291, 68, 20, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, "Reset", 502, 291, 68, 20, vmx, vmy, ReplayXUi.Style.NORMAL);

		// --- Card D: shaders ---
		UiDrawHelper.drawGlowPanel(g, 10, 320, 580, 26, 4,
				ThemeColors.ABOUT_BG, 0xEE0D091B, ThemeColors.ROW_BORDER, false);
		String shaderStatus = IrisBridge.statusSummary();
		ui.text(g, "Shaders: " + shaderStatus, 18, 326, 0.76f,
				IrisBridge.isShaderPackInUse() ? 0xFF9BFFC4 : ThemeColors.TEXT_SECONDARY, false);
		Path outDir = VideoRenderSettings.resolveOutputDirectory(screen.mc().gameDirectory.toPath(),
				settings.outputDirectory);
		ui.text(g, "Free " + VideoRenderSettings.formatUsableSpace(outDir), 408, 326, 0.72f,
				ThemeColors.TEXT_HINT, false);
		ui.button(g, "Shader Pack", 488, 322, 92, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
	}

	@Override
	public boolean click(ReplayXUi ui, double vmx, double vmy, int button) {
		if (button != 0) return false;
		ReplayXScreen screen = ui.screen;
		ensureConfig(screen);
		VideoRenderManager rm = VideoRenderManager.get();

		// Start / pause / cancel / output
		if (ui.hit(vmx, vmy, 438, 86, 142, 20)) {
			startRender(screen);
			return true;
		}
		if (rm.isRendering()) {
			if (ui.hit(vmx, vmy, 438, 110, 66, 16)) {
				rm.togglePause();
				screen.showNotice(rm.isPaused() ? "Render paused" : "Render resumed");
				return true;
			}
			if (ui.hit(vmx, vmy, 510, 110, 70, 16)) {
				rm.cancelRender();
				screen.showNotice("Render cancelled");
				return true;
			}
		} else {
			if (ui.hit(vmx, vmy, 438, 110, 70, 16)) {
				Path outDir = VideoRenderSettings.resolveOutputDirectory(
						screen.mc().gameDirectory.toPath(), settings.outputDirectory);
				ReplayXUi.openPath(outDir);
				screen.showNotice("Opened " + outDir.getFileName());
				return true;
			}
			if (ui.hit(vmx, vmy, 512, 110, 68, 16)) {
				rm.resetStatus();
				screen.showNotice("Status cleared");
				return true;
			}
		}

		// Video settings cycles
		if (ui.hit(vmx, vmy, 20, 152, 268, 20)) {
			settings.resolution = settings.resolution.next();
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 306, 152, 264, 20)) {
			int[] fps = VideoRenderSettings.FPS_OPTIONS;
			for (int i = 0; i < fps.length; i++) {
				if (fps[i] > settings.fps) { settings.fps = fps[i]; persistConfig(); return true; }
			}
			settings.fps = fps[0];
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 20, 176, 268, 20)) {
			settings.quality = settings.quality.next();
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 306, 176, 264, 20)) {
			double[] speeds = VideoRenderSettings.SPEED_OPTIONS;
			for (double s : speeds) {
				if (s > settings.videoSpeed + 0.01) { settings.videoSpeed = s; persistConfig(); return true; }
			}
			settings.videoSpeed = speeds[0];
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 20, 200, 268, 20)) {
			settings.encoderMode = settings.encoderMode.next();
			persistConfig();
			screen.showNotice("Encoder: " + settings.encoderMode.label);
			return true;
		}
		if (ui.hitStepperLeft(306, 264, vmx, vmy, 200, 20)
				|| ui.hitStepperRight(306, 264, vmx, vmy, 200, 20)) {
			int d = ui.hitStepperRight(306, 264, vmx, vmy, 200, 20) ? 2 : -2;
			settings.renderDistance = Math.max(2, Math.min(32, settings.renderDistance + d));
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 20, 224, 130, 20)) {
			settings.useCinematicCamera = !settings.useCinematicCamera;
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 156, 224, 132, 20)) {
			settings.lowMemoryMode = !settings.lowMemoryMode;
			persistConfig();
			screen.showNotice("Low-Memory Mode " + (settings.lowMemoryMode ? "ON" : "OFF"));
			return true;
		}
		if (ui.hit(vmx, vmy, 306, 224, 264, 20)) {
			settings.requireShaders = !settings.requireShaders;
			persistConfig();
			return true;
		}

		// Custom resolution & output
		if (ui.hitStepperLeft(20, 180, vmx, vmy, 270, 21)
				|| ui.hitStepperRight(20, 180, vmx, vmy, 270, 21)) {
			int d = ui.hitStepperRight(20, 180, vmx, vmy, 270, 21) ? 160 : -160;
			settings.customWidth = Math.max(VideoRenderSettings.MIN_CUSTOM_DIM,
					Math.min(VideoRenderSettings.MAX_CUSTOM_DIM, settings.effectiveWidth() + d));
			settings.resolution = VideoRenderSettings.Resolution.CUSTOM;
			persistConfig();
			return true;
		}
		if (ui.hitStepperLeft(206, 180, vmx, vmy, 270, 21)
				|| ui.hitStepperRight(206, 180, vmx, vmy, 270, 21)) {
			int d = ui.hitStepperRight(206, 180, vmx, vmy, 270, 21) ? 90 : -90;
			settings.customHeight = Math.max(VideoRenderSettings.MIN_CUSTOM_DIM,
					Math.min(VideoRenderSettings.MAX_CUSTOM_DIM, settings.effectiveHeight() + d));
			settings.resolution = VideoRenderSettings.Resolution.CUSTOM;
			persistConfig();
			return true;
		}
		if (ui.hit(vmx, vmy, 396, 270, 174, 21)) {
			Path outDir = VideoRenderSettings.resolveOutputDirectory(
					screen.mc().gameDirectory.toPath(), settings.outputDirectory);
			ReplayXUi.openPath(outDir);
			screen.showNotice("Opened output folder");
			return true;
		}
		if (TabCommon.clickField(screen, OUTPUT_FIELD, ui, vmx, vmy, 66, 291, 356, 20)) return true;
		if (ui.hit(vmx, vmy, 428, 291, 68, 20)) {
			settings.outputDirectory = outputBuf.toString().trim();
			persistConfig();
			Path resolved = VideoRenderSettings.resolveOutputDirectory(
					screen.mc().gameDirectory.toPath(), settings.outputDirectory);
			screen.showNotice("Output: " + resolved.getFileName());
			return true;
		}
		if (ui.hit(vmx, vmy, 502, 291, 68, 20)) {
			settings.outputDirectory = "";
			outputBuf.setLength(0);
			screen.setFocusedTextField("");
			persistConfig();
			screen.showNotice("Output reset to default");
			return true;
		}

		// Shader pack selector
		if (ui.hit(vmx, vmy, 488, 322, 92, 22)) {
			List<String> packs = IrisBridge.listAvailableShaderPacks(screen.mc().gameDirectory.toPath());
			if (!IrisBridge.isIrisLoaded()) {
				screen.showNotice("Iris Shaders not installed - using vanilla rendering", ThemeColors.STOP_BTN_BORDER);
				return true;
			}
			if (packs.isEmpty()) {
				screen.showNotice("No shader packs in shaderpacks/ folder", ThemeColors.STOP_BTN_BORDER);
				return true;
			}
			String current = IrisBridge.getCurrentPackName();
			int idx = -1;
			for (int i = 0; i < packs.size(); i++) {
				if (packs.get(i).equalsIgnoreCase(current) || current.contains(packs.get(i))) {
					idx = i;
					break;
				}
			}
			String next = packs.get((idx + 1) % packs.size());
			if (IrisBridge.setShaderPack(next)) {
				screen.showNotice("Shader pack: " + next);
			} else {
				screen.showNotice("Could not load pack - check Iris logs", ThemeColors.STOP_BTN_BORDER);
			}
			return true;
		}
		return false;
	}

	private boolean hasReplay(ReplayXScreen screen) {
		return screen.getSelectedEntry() != null || ReplayManager.get().isReplaying();
	}

	private void startRender(ReplayXScreen screen) {
		VideoRenderManager rm = VideoRenderManager.get();
		if (rm.isRendering()) return;
		ReplayStorage.ReplayEntry entry = screen.getSelectedEntry();
		ReplayManager replay = ReplayManager.get();
		if (entry == null && replay.isReplaying()) entry = replay.getSelectedEntry();
		if (entry == null) {
			screen.showNotice("Select a replay in Recordings first", ThemeColors.STOP_BTN_BORDER);
			return;
		}
		settings.outputDirectory = outputBuf.toString().trim();
		persistConfig();

		CameraPath path = CameraPath.load(entry.directory);
		if (replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(entry.directory)) {
			path = replay.getCameraPath();
		}
		rm.resetStatus();
		if (rm.startRender(entry, settings, path)) {
			screen.showNotice("Rendering " + settings.effectiveWidth() + "x" + settings.effectiveHeight()
					+ " MP4 (" + rm.getEncoderName() + ")");
		} else {
			screen.showNotice(rm.getLastError().isEmpty() ? "Render failed to start" : rm.getLastError(),
					ThemeColors.STOP_BTN_BORDER);
		}
	}

	@Override
	public boolean charTyped(ReplayXUi ui, CharacterEvent event) {
		return TabCommon.typeInto(ui.screen, OUTPUT_FIELD, outputBuf, 180, event, null);
	}

	@Override
	public boolean key(ReplayXUi ui, KeyEvent event) {
		if (OUTPUT_FIELD.equals(ui.screen.getFocusedTextField())
				&& event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN) {
			settings.outputDirectory = outputBuf.toString().trim();
			persistConfig();
			ui.screen.setFocusedTextField("");
			ui.screen.showNotice("Output folder updated");
			return true;
		}
		return TabCommon.typeInto(ui.screen, OUTPUT_FIELD, outputBuf, 180, null, event);
	}
}
