package com.replayx.gui.tabs;

import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayXUi;
import com.replayx.gui.ThemeColors;
import com.replayx.gui.UiDrawHelper;
import com.replayx.recording.FrameSnapshot;
import com.replayx.recording.ReplayStorage;
import com.replayx.replay.CameraPath;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.io.IOException;
import java.util.List;

/** Section 3 — Visual keyframe editor, smooth spline paths and multiple cinematic camera angles. */
public final class CameraEditorTab implements TabPanel {
	private java.nio.file.Path boundDir = null;
	private boolean boundLive = false;
	private CameraPath path = new CameraPath();
	private int selectedKf = -1;
	private int scroll = 0;
	private int orbitRadius = 12;

	@Override
	public String id() { return "CAMERA_EDITOR"; }

	private ReplayStorage.ReplayEntry activeEntry(ReplayXScreen screen) {
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() != null) return replay.getSelectedEntry();
		return screen.getSelectedEntry();
	}

	private void ensureLoaded(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		if (e == null) {
			boundDir = null;
			boundLive = false;
			path = new CameraPath();
			selectedKf = -1;
			return;
		}
		ReplayManager replay = ReplayManager.get();
		boolean live = replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory);
		if (boundDir != null && boundDir.equals(e.directory) && boundLive == live) {
			return;
		}
		boundDir = e.directory;
		boundLive = live;
		path = live ? replay.getCameraPath() : CameraPath.load(e.directory);
		selectedKf = path.keyframes.isEmpty() ? -1 : 0;
		scroll = 0;
	}

	private void savePath(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		if (e == null) return;
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory)) {
			replay.saveCameraPath();
		} else {
			path.save(e.directory);
		}
	}

	private int durationTicks(ReplayStorage.ReplayEntry e) {
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory)) {
			return Math.max(20, replay.getTotalTicks());
		}
		return Math.max(20, e.metadata.durationTicks);
	}

	private CameraPath.Keyframe currentPoseKeyframe(ReplayXScreen screen, ReplayStorage.ReplayEntry e, double tick) {
		Minecraft mc = screen.mc();
		ReplayManager replay = ReplayManager.get();
		boolean live = replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory);
		if (live && mc.player != null) {
			return new CameraPath.Keyframe(tick,
					mc.player.getX(), mc.player.getY(), mc.player.getZ(),
					mc.player.getYRot(), mc.player.getXRot(), mc.options.fov().get());
		}
		return new CameraPath.Keyframe(tick,
				e.metadata.startX, e.metadata.startY + 2.0, e.metadata.startZ,
				e.metadata.startYaw, e.metadata.startPitch, 70.0f);
	}

	@Override
	public void render(ReplayXUi ui, GuiGraphicsExtractor g, double vmx, double vmy, float partialTick) {
		ReplayXScreen screen = ui.screen;
		ReplayStorage.ReplayEntry e = activeEntry(screen);
		ensureLoaded(screen, e);

		if (e == null) {
			UiDrawHelper.drawGlowPanel(g, 10, 82, 580, 260, 6,
					ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, true);
			ui.textCentered(g, "Camera Editor", 10, 140, 580, 1.4f, ThemeColors.TITLE_LIGHT, true);
			ui.textCentered(g, "Select a replay in Recordings first to build a cinematic camera path.",
					10, 170, 580, 0.85f, ThemeColors.TEXT_SECONDARY, false);
			ui.button(g, "Go to Recordings", 230, 200, 140, 26, vmx, vmy, ReplayXUi.Style.PRIMARY);
			return;
		}

		ReplayManager replay = ReplayManager.get();
		boolean live = replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory);
		int total = durationTicks(e);

		// --- Card A: path state ---
		UiDrawHelper.drawGlowPanel(g, 10, 82, 580, 54, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.text(g, "Camera Path - " + path.keyframes.size() + " keyframes", 20, 89, 0.96f,
				ThemeColors.TITLE_LIGHT, true);
		ui.toggle(g, "Enable Path", 340, 87, 112, 17, path.enabled, vmx, vmy);
		ui.toggle(g, "Smooth Spline", 458, 87, 122, 17, path.smoothSpline, vmx, vmy);
		ui.text(g, "Duration " + TabCommon.timeFromTicks(total)
						+ (live ? " - LIVE REPLAY - tick " + replay.getCurrentTick() : " - Edit & preview"),
				20, 111, 0.76f, ThemeColors.TEXT_SECONDARY, false);
		ui.toggle(g, "Free Fly", 340, 111, 112, 17, live && replay.isFreeFlyEditor(), vmx, vmy);
		ui.button(g, "Preview Path", 458, 111, 122, 18, vmx, vmy, ReplayXUi.Style.PRIMARY);

		// --- Card B: angle presets ---
		UiDrawHelper.drawGlowPanel(g, 10, 142, 580, 50, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 146, 560, "Cinematic Angle Presets");
		ui.button(g, "Orbit 360 deg", 20, 164, 76, 21, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Flyby", 100, 164, 62, 21, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Chase Player", 166, 164, 90, 21, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Top-Down", 260, 164, 76, 21, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Clear", 340, 164, 60, 21, vmx, vmy, ReplayXUi.Style.DANGER);
		ui.stepper(g, "Radius", orbitRadius, 4, 48, 408, 163, 172, 22, vmx, vmy);

		// --- Card C: keyframes + fine tuning ---
		UiDrawHelper.drawGlowPanel(g, 10, 198, 580, 112, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 203, 340, "Keyframes");
		ui.section(g, 370, 203, 210, "Selected Keyframe");

		int visible = 3;
		int maxScroll = Math.max(0, path.keyframes.size() - visible);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
		for (int i = 0; i < visible && scroll + i < path.keyframes.size(); i++) {
			CameraPath.Keyframe kf = path.keyframes.get(scroll + i);
			int y = 220 + i * 27;
			boolean sel = (scroll + i) == selectedKf;
			boolean hov = ui.hit(vmx, vmy, 20, y, 340, 24);
			UiDrawHelper.drawGlowPanel(g, 20, y, 340, 24, 3,
					sel ? 0xF4271948 : (hov ? ThemeColors.CARD_BG_HOVER : ThemeColors.STATUS_BG),
					0xEE0E0A1D,
					sel ? ThemeColors.OUTER_BORDER_LIGHT : ThemeColors.ROW_BORDER, sel);
			ui.text(g, String.format("#%d  t=%.0f (%.1fs)   %s", scroll + i + 1, kf.tick, kf.tick / 20.0,
					TabCommon.formatCoords(kf.x, kf.y, kf.z)),
					26, y + 4, 0.73f, ThemeColors.TEXT_PRIMARY, false);
			ui.text(g, String.format("yaw %.0f  pitch %.0f  fov %.0f", kf.yaw, kf.pitch, kf.fov),
					26, y + 14, 0.68f, ThemeColors.TEXT_SECONDARY, false);
			ui.button(g, "Go", 304, y + 4, 26, 16, vmx, vmy, ReplayXUi.Style.NORMAL);
			ui.button(g, "x", 332, y + 4, 24, 16, vmx, vmy, ReplayXUi.Style.DANGER);
		}
		if (path.keyframes.isEmpty()) {
			ui.text(g, "No keyframes yet - click '+ Add Keyframe', or choose an angle preset above.",
					24, 240, 0.78f, ThemeColors.TEXT_SECONDARY, false);
		}

		CameraPath.Keyframe selKf = selectedKf >= 0 && selectedKf < path.keyframes.size()
				? path.keyframes.get(selectedKf) : null;
		if (selKf != null) {
			ui.stepper(g, "Tick", (int) selKf.tick, 0, total, 370, 218, 210, 20, vmx, vmy);
			ui.stepper(g, "Yaw", (int) Math.round(selKf.yaw), -180, 180, 370, 241, 210, 20, vmx, vmy);
			ui.stepper(g, "Pitch", (int) Math.round(selKf.pitch), -90, 90, 370, 264, 210, 20, vmx, vmy);
			ui.stepper(g, "FOV", (int) Math.round(selKf.fov), 30, 110, 370, 287, 210, 20, vmx, vmy);
		} else {
			ui.text(g, "Select or add a keyframe to adjust tick, orientation and FOV.",
					376, 246, 0.76f, ThemeColors.TEXT_SECONDARY, false);
		}

		// --- Card D: actions ---
		UiDrawHelper.drawGlowPanel(g, 10, 316, 580, 30, 4,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		ui.button(g, "+ Add Keyframe", 18, 320, 94, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, "Update Pose", 116, 320, 84, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Delete KF", 204, 320, 74, 22, vmx, vmy, ReplayXUi.Style.DANGER);
		ui.button(g, "Save Path", 282, 320, 74, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Play Path", 360, 320, 70, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, "Render Studio", 434, 320, 92, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Viewer", 530, 320, 52, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
	}

	@Override
	public boolean click(ReplayXUi ui, double vmx, double vmy, int button) {
		if (button != 0) return false;
		ReplayXScreen screen = ui.screen;
		ReplayStorage.ReplayEntry e = activeEntry(screen);
		if (e == null) {
			if (ui.hit(vmx, vmy, 230, 200, 140, 26)) screen.setTab(ReplayXScreen.Tab.RECORDINGS);
			return true;
		}
		ensureLoaded(screen, e);
		ReplayManager replay = ReplayManager.get();
		boolean live = replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory);
		int total = durationTicks(e);

		if (ui.hit(vmx, vmy, 340, 87, 112, 17)) { path.enabled = !path.enabled; savePath(screen, e); return true; }
		if (ui.hit(vmx, vmy, 458, 87, 122, 17)) { path.smoothSpline = !path.smoothSpline; savePath(screen, e); return true; }
		if (ui.hit(vmx, vmy, 340, 111, 112, 17)) {
			if (live) {
				boolean next = !replay.isFreeFlyEditor();
				replay.setFreeFlyEditor(next);
				replay.setPaused(true);
				screen.showNotice(next ? "Free Fly ON - move camera, then '+ Add Keyframe'" : "Free Fly OFF");
			} else {
				screen.showNotice("Start the replay first to use Free Fly", ThemeColors.STOP_BTN_BORDER);
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 458, 111, 122, 18) || ui.hit(vmx, vmy, 360, 320, 70, 22)) {
			if (!path.hasPath()) {
				screen.showNotice("Create keyframes or an angle preset first", ThemeColors.STOP_BTN_BORDER);
				return true;
			}
			path.enabled = true;
			savePath(screen, e);
			if (live) {
				replay.setCinematicPreview(true);
				replay.setFreeFlyEditor(false);
				replay.setPaused(false);
				screen.mc().gui.setScreen(null);
			} else if (startReplay(screen, e)) {
				screen.mc().gui.setScreen(null);
			}
			return true;
		}

		double cx = e.metadata.startX, cy = e.metadata.startY, cz = e.metadata.startZ;
		if (live && screen.mc().player != null) {
			cx = screen.mc().player.getX();
			cy = screen.mc().player.getY();
			cz = screen.mc().player.getZ();
		}
		if (ui.hit(vmx, vmy, 20, 164, 76, 21)) {
			path.applyOrbitPreset(cx, cy, cz, orbitRadius, Math.max(2.0, orbitRadius / 2.0), total);
			selectedKf = 0;
			savePath(screen, e);
			screen.showNotice("Orbit 360 deg angle created (" + path.keyframes.size() + " keyframes)");
			return true;
		}
		if (ui.hit(vmx, vmy, 100, 164, 62, 21)) {
			path.applyFlybyPreset(cx, cy, cz, e.metadata.startYaw, total);
			selectedKf = 0;
			savePath(screen, e);
			screen.showNotice("Flyby angle created");
			return true;
		}
		if (ui.hit(vmx, vmy, 166, 164, 90, 21)) {
			List<FrameSnapshot> frames = live ? replay.getRecordedFrames() : loadFrames(e);
			if (frames.isEmpty()) {
				screen.showNotice("No recorded frames for chase camera", ThemeColors.STOP_BTN_BORDER);
			} else {
				path.applyChasePreset(frames, Math.max(4, orbitRadius * 0.7), Math.max(2.0, orbitRadius * 0.35));
				selectedKf = 0;
				savePath(screen, e);
				screen.showNotice("Chase Player angle created (" + path.keyframes.size() + " keyframes)");
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 260, 164, 76, 21)) {
			path.applyTopDownPreset(cx, cy, cz, orbitRadius, Math.max(16.0, orbitRadius * 2.0), total);
			selectedKf = 0;
			savePath(screen, e);
			screen.showNotice("Top-Down angle created");
			return true;
		}
		if (ui.hit(vmx, vmy, 340, 164, 60, 21)) {
			path.clear();
			selectedKf = -1;
			savePath(screen, e);
			screen.showNotice("Camera path cleared");
			return true;
		}
		if (ui.hitStepperLeft(408, 172, vmx, vmy, 163, 22)) {
			orbitRadius = Math.max(4, orbitRadius - 2); return true;
		}
		if (ui.hitStepperRight(408, 172, vmx, vmy, 163, 22)) {
			orbitRadius = Math.min(48, orbitRadius + 2); return true;
		}

		// Keyframe rows
		for (int i = 0; i < 3 && scroll + i < path.keyframes.size(); i++) {
			int y = 220 + i * 27;
			int idx = scroll + i;
			if (ui.hit(vmx, vmy, 304, y + 4, 26, 16)) {
				CameraPath.Keyframe kf = path.keyframes.get(idx);
				if (live) replay.seekToTick(kf.tick);
				else screen.showNotice("Keyframe at " + TabCommon.timeFromTicks((int) kf.tick));
				selectedKf = idx;
				return true;
			}
			if (ui.hit(vmx, vmy, 332, y + 4, 24, 16)) {
				path.removeAt(idx);
				selectedKf = Math.max(-1, Math.min(selectedKf, path.keyframes.size() - 1));
				savePath(screen, e);
				screen.showNotice("Keyframe removed");
				return true;
			}
			if (ui.hit(vmx, vmy, 20, y, 340, 24)) {
				selectedKf = idx;
				return true;
			}
		}

		// Selected keyframe fine tuning
		CameraPath.Keyframe kf = selectedKf >= 0 && selectedKf < path.keyframes.size()
				? path.keyframes.get(selectedKf) : null;
		if (kf != null) {
			if (stepperDelta(370, 210, vmx, vmy, 218, 20) != 0) {
				kf.tick = Math.max(0, Math.min(total, kf.tick + stepperDelta(370, 210, vmx, vmy, 218, 20) * 5));
				path.sort();
				selectedKf = path.keyframes.indexOf(kf);
				savePath(screen, e); return true;
			}
			int dYaw = stepperDelta(370, 210, vmx, vmy, 241, 20);
			if (dYaw != 0) { kf.yaw = wrapAngle(kf.yaw + dYaw * 5); savePath(screen, e); return true; }
			int dPitch = stepperDelta(370, 210, vmx, vmy, 264, 20);
			if (dPitch != 0) { kf.pitch = Math.max(-90, Math.min(90, kf.pitch + dPitch * 5)); savePath(screen, e); return true; }
			int dFov = stepperDelta(370, 210, vmx, vmy, 287, 20);
			if (dFov != 0) { kf.fov = Math.max(30, Math.min(110, kf.fov + dFov * 5)); savePath(screen, e); return true; }
		}

		// Bottom actions
		if (ui.hit(vmx, vmy, 18, 320, 94, 22)) {
			double tick = live ? replay.getCurrentTick() : (kf != null ? Math.min(total, kf.tick + 40) : 0);
			CameraPath.Keyframe added = currentPoseKeyframe(screen, e, tick);
			path.addOrReplace(added);
			path.enabled = true;
			selectedKf = path.keyframes.indexOf(added);
			savePath(screen, e);
			screen.showNotice("Keyframe added at " + TabCommon.timeFromTicks((int) tick));
			return true;
		}
		if (ui.hit(vmx, vmy, 116, 320, 84, 22)) {
			if (kf != null) {
				CameraPath.Keyframe pose = currentPoseKeyframe(screen, e, kf.tick);
				kf.x = pose.x; kf.y = pose.y; kf.z = pose.z;
				kf.yaw = pose.yaw; kf.pitch = pose.pitch; kf.fov = pose.fov;
				savePath(screen, e);
				screen.showNotice("Keyframe updated from current camera pose");
			} else {
				screen.showNotice("No keyframe selected", ThemeColors.STOP_BTN_BORDER);
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 204, 320, 74, 22)) {
			if (kf != null) {
				path.removeAt(selectedKf);
				selectedKf = Math.max(-1, Math.min(selectedKf, path.keyframes.size() - 1));
				savePath(screen, e);
				screen.showNotice("Keyframe deleted");
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 282, 320, 74, 22)) {
			savePath(screen, e);
			screen.showNotice("Camera path saved");
			return true;
		}
		if (ui.hit(vmx, vmy, 434, 320, 92, 22)) {
			savePath(screen, e);
			screen.setTab(ReplayXScreen.Tab.RENDER_STUDIO);
			return true;
		}
		if (ui.hit(vmx, vmy, 530, 320, 52, 22)) {
			screen.setTab(ReplayXScreen.Tab.REPLAY_VIEWER);
			return true;
		}
		return false;
	}

	private static int stepperDelta(int x, int w, double vmx, double vmy, int y, int h) {
		int vy = y + (h - 16) / 2;
		int rx = x + w - 23;
		int lx = rx - 16 - 34;
		if (UiDrawHelper.hit(vmx, vmy, rx, vy, 16, 16)) return 1;
		if (UiDrawHelper.hit(vmx, vmy, lx, vy, 16, 16)) return -1;
		return 0;
	}

	private static float wrapAngle(float a) {
		float r = ((a + 180.0f) % 360.0f + 360.0f) % 360.0f - 180.0f;
		return r;
	}

	private static List<FrameSnapshot> loadFrames(ReplayStorage.ReplayEntry e) {
		try {
			return ReplayStorage.loadAllFrames(e.directory);
		} catch (IOException ignored) {
			return List.of();
		}
	}

	private static boolean startReplay(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		return ReplayManager.get().startReplay(e, com.replayx.config.ModConfig.get().gameplayRenderDistance);
	}

	@Override
	public boolean scroll(ReplayXUi ui, double vmx, double vmy, double delta) {
		if (delta > 0) scroll++;
		else if (delta < 0) scroll--;
		return true;
	}
}
