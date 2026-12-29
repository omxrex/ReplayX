package com.replayx.gui.tabs;

import com.replayx.config.ModConfig;
import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayXUi;
import com.replayx.gui.ThemeColors;
import com.replayx.gui.UiDrawHelper;
import com.replayx.recording.ReplayStorage;
import com.replayx.replay.CameraPath;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/** Section 2 — Timeline editor, play/pause/seek, speed control and live camera modes. */
public final class ReplayViewerTab implements TabPanel {
	private static final double[] SPEEDS = {0.25, 0.5, 1.0, 1.5, 2.0, 4.0};
	private static final int TRACK_X = 20, TRACK_Y = 174, TRACK_W = 560, TRACK_H = 24;

	private double scrubTick = -1.0;
	private boolean draggingTimeline = false;

	@Override
	public String id() { return "REPLAY_VIEWER"; }

	private ReplayStorage.ReplayEntry activeEntry(ReplayXScreen screen) {
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() != null) return replay.getSelectedEntry();
		return screen.getSelectedEntry();
	}

	private int totalTicks(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() == e) {
			return Math.max(1, replay.getTotalTicks());
		}
		return Math.max(1, e != null ? e.metadata.durationTicks : 1);
	}

	private double playhead(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() == e) {
			return replay.getCurrentTick();
		}
		return Math.max(0, scrubTick);
	}

	@Override
	public void render(ReplayXUi ui, GuiGraphicsExtractor g, double vmx, double vmy, float partialTick) {
		ReplayXScreen screen = ui.screen;
		ReplayManager replay = ReplayManager.get();
		ModConfig cfg = ModConfig.get();
		ReplayStorage.ReplayEntry e = activeEntry(screen);

		// --- Active replay header ---
		UiDrawHelper.drawGlowPanel(g, 10, 82, 580, 52, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		if (e == null) {
			ui.text(g, "No replay selected", 20, 91, 1.0f, ThemeColors.TITLE_LIGHT, true);
			ui.text(g, "Select a saved replay in Recordings to scrub the timeline, play back, and edit camera angles.",
					20, 109, 0.78f, ThemeColors.TEXT_SECONDARY, false);
			ui.button(g, "Go to Recordings", 448, 92, 130, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
			ui.button(g, "Pick Latest", 448, 116, 130, 16, vmx, vmy, ReplayXUi.Style.NORMAL);
			return;
		}

		boolean isThisReplay = replay.isReplaying()
				&& replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory);
		ui.text(g, (isThisReplay ? "[LIVE]  " : "[READY]  ") + safeName(e), 20, 89, 0.96f,
				isThisReplay ? ThemeColors.TITLE_LIGHT : ThemeColors.TEXT_PRIMARY, false);
		String sub = "Duration " + TabCommon.timeFromTicks(e.metadata.durationTicks)
				+ " - " + e.metadata.recordedChunksCount + " chunks (" + e.metadata.maxCapturedRadius + "ch)"
				+ " - " + e.metadata.formattedStorage();
		if (isThisReplay) {
			sub += " - " + replay.getAppliedChunksCount() + "/" + replay.getIndexedChunksCount() + " chunks loaded";
		}
		ui.text(g, sub, 20, 106, 0.75f, ThemeColors.TEXT_SECONDARY, false);

		ui.button(g, isThisReplay ? "Return to Game" : "Play Replay",
				404, 88, 92, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, isThisReplay ? "Stop Replay" : "Load Timeline",
				502, 88, 78, 22, vmx, vmy, ReplayXUi.Style.DANGER);
		ui.toggle(g, "Cinematic Camera", 404, 114, 176, 16,
				replay.isCinematicPreviewEnabled(), vmx, vmy);

		// --- Timeline card ---
		UiDrawHelper.drawGlowPanel(g, 10, 140, 580, 106, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);
		int total = totalTicks(screen, e);
		double head = playhead(screen, e);
		ui.text(g, "Timeline Editor", 20, 146, 0.95f, ThemeColors.TITLE_LIGHT, true);
		ui.text(g, TabCommon.timeFromTicks((int) head) + "  /  " + TabCommon.timeFromTicks(total)
						+ "  (tick " + (int) head + "/" + total + ")",
				394, 148, 0.80f, ThemeColors.TEXT_ACCENT, false);

		UiDrawHelper.fillRoundedRect(g, TRACK_X, TRACK_Y, TRACK_W, TRACK_H, 3, 0xFF0B0817);
		UiDrawHelper.drawRoundedBorder(g, TRACK_X, TRACK_Y, TRACK_W, TRACK_H, 3, ThemeColors.VALUE_BOX_BORDER);
		float frac = (float) Math.max(0.0, Math.min(1.0, head / total));
		int filled = (int) (frac * (TRACK_W - 4));
		if (filled > 0) {
			UiDrawHelper.fillRoundedGradient(g, TRACK_X + 2, TRACK_Y + 2, filled, TRACK_H - 4, 2,
					ThemeColors.START_BTN_TOP, ThemeColors.START_BTN_BOT);
		}
		for (int i = 1; i < 10; i++) {
			int x = TRACK_X + (TRACK_W * i) / 10;
			g.fill(x, TRACK_Y + 2, x + 1, TRACK_Y + TRACK_H - 2, 0x553C2A66);
		}
		// Keyframe markers from this replay's camera path
		CameraPath path = isThisReplay ? replay.getCameraPath() : CameraPath.load(e.directory);
		for (CameraPath.Keyframe kf : path.keyframes) {
			int kx = TRACK_X + 2 + (int) Math.max(0, Math.min(1, kf.tick / total)) * (TRACK_W - 4);
			UiDrawHelper.fillRoundedRect(g, kx - 2, TRACK_Y - 3, 4, 6, 1, 0xFFFFC857);
		}
		int px = TRACK_X + 2 + filled;
		g.fill(px - 1, TRACK_Y - 5, px + 2, TRACK_Y + TRACK_H + 5, 0xFFFFFFFF);
		UiDrawHelper.fillRoundedRect(g, px - 5, TRACK_Y - 7, 10, 6, 2, ThemeColors.OUTER_BORDER_LIGHT);
		for (int i = 0; i <= 4; i++) {
			int lx = TRACK_X + (TRACK_W * i) / 4;
			String label = TabCommon.timeFromTicks((total * i) / 4);
			ui.text(g, label, lx - ui.textW(label, 0.70f) / 2.0f, TRACK_Y + TRACK_H + 4,
					0.70f, ThemeColors.TEXT_SECONDARY, false);
		}

		// Playback row
		ui.button(g, "|<", 20, 211, 34, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "-10s", 58, 211, 48, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, isThisReplay && !replay.isPaused() ? "Pause" : "Play",
				110, 211, 66, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, "+10s", 180, 211, 48, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, ">|", 232, 211, 34, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Speed " + String.format("%.2g", isThisReplay ? replay.getPlaybackSpeed() : cfg.playbackSpeed) + "x",
				272, 211, 86, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Free Fly", 364, 211, 72, 22, vmx, vmy,
				isThisReplay && replay.isFreeFlyEditor() ? ReplayXUi.Style.PRIMARY : ReplayXUi.Style.NORMAL);
		ui.stepper(g, "Chunks",
				isThisReplay ? replay.getReplayRenderDistance() : Math.min(cfg.gameplayRenderDistance, 16),
				2, 32, 428, 211, 154, 22, vmx, vmy);

		// --- Quick links / help ---
		UiDrawHelper.drawGlowPanel(g, 10, 252, 580, 94, 5,
				ThemeColors.ABOUT_BG, 0xEE0D091B, ThemeColors.ROW_BORDER, false);
		ui.section(g, 20, 259, 560, "Playback & Camera Controls");
		ui.text(g, "- Click or drag the timeline to seek    - Space pauses while in game    - F opens ReplayX anywhere",
				20, 282, 0.76f, ThemeColors.TEXT_SECONDARY, false);
		ui.text(g, "- Free Fly lets you position the camera while paused; add keyframes in Camera Editor",
				20, 296, 0.76f, ThemeColors.TEXT_SECONDARY, false);
		ui.button(g, "Camera Editor", 20, 314, 100, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Rendering Studio", 126, 314, 112, 22, vmx, vmy, ReplayXUi.Style.PRIMARY);
		ui.button(g, "Open Replay Folder", 244, 314, 116, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Save Camera Path", 366, 314, 106, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
		ui.button(g, "Recordings", 478, 314, 100, 22, vmx, vmy, ReplayXUi.Style.NORMAL);
	}

	@Override
	public boolean click(ReplayXUi ui, double vmx, double vmy, int button) {
		ReplayXScreen screen = ui.screen;
		ReplayManager replay = ReplayManager.get();
		ModConfig cfg = ModConfig.get();
		ReplayStorage.ReplayEntry e = activeEntry(screen);
		if (button != 0) return false;

		if (e == null) {
			if (ui.hit(vmx, vmy, 448, 92, 130, 22)) {
				screen.setTab(ReplayXScreen.Tab.RECORDINGS);
				return true;
			}
			if (ui.hit(vmx, vmy, 448, 116, 130, 16)) {
				List<ReplayStorage.ReplayEntry> list =
						ReplayStorage.listReplays(screen.mc().gameDirectory.toPath());
				if (list.isEmpty()) {
					screen.showNotice("No saved replays found", ThemeColors.STOP_BTN_BORDER);
				} else {
					screen.setSelectedEntry(list.get(0));
					screen.showNotice("Selected latest replay");
				}
				return true;
			}
			return false;
		}

		boolean isThisReplay = replay.isReplaying()
				&& replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(e.directory);

		if (ui.hit(vmx, vmy, 404, 88, 92, 22)) {
			if (isThisReplay) {
				screen.mc().gui.setScreen(null);
			} else if (startReplay(screen, e)) {
				screen.mc().gui.setScreen(null);
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 502, 88, 78, 22)) {
			if (isThisReplay) {
				replay.stopReplay();
				screen.showNotice("Replay stopped");
			} else {
				startReplay(screen, e);
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 404, 114, 176, 16)) {
			if (isThisReplay) {
				boolean next = !replay.isCinematicPreviewEnabled();
				if (next && !replay.getCameraPath().hasPath()) {
					screen.showNotice("No camera keyframes yet - create them in Camera Editor",
							ThemeColors.STOP_BTN_BORDER);
				} else {
					replay.setCinematicPreview(next);
					screen.showNotice("Camera: " + (next ? "Cinematic Path" : "Player Perspective"));
				}
			} else {
				CameraPath cp = CameraPath.load(e.directory);
				cp.enabled = !cp.enabled;
				cp.save(e.directory);
				screen.showNotice("Cinematic path " + (cp.enabled ? "enabled" : "disabled") + " for playback");
			}
			return true;
		}

		// Timeline click / drag
		if (ui.hit(vmx, vmy, TRACK_X, TRACK_Y - 7, TRACK_W, TRACK_H + 14)) {
			draggingTimeline = true;
			seekFromMouse(screen, e, vmx, isThisReplay);
			return true;
		}

		int total = totalTicks(screen, e);
		double head = playhead(screen, e);
		if (ui.hit(vmx, vmy, 20, 211, 34, 22)) { seekTo(screen, e, isThisReplay, 0); return true; }
		if (ui.hit(vmx, vmy, 58, 211, 48, 22)) { seekTo(screen, e, isThisReplay, head - 200); return true; }
		if (ui.hit(vmx, vmy, 110, 211, 66, 22)) {
			if (isThisReplay) {
				replay.togglePause();
				screen.showNotice(replay.isPaused() ? "Playback paused" : "Playback resumed");
			} else if (startReplay(screen, e)) {
				replay.setPaused(true);
				screen.showNotice("Replay loaded & paused");
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 180, 211, 48, 22)) { seekTo(screen, e, isThisReplay, head + 200); return true; }
		if (ui.hit(vmx, vmy, 232, 211, 34, 22)) { seekTo(screen, e, isThisReplay, total - 1); return true; }
		if (ui.hit(vmx, vmy, 272, 211, 86, 22)) {
			double cur = isThisReplay ? replay.getPlaybackSpeed() : cfg.playbackSpeed;
			double next = SPEEDS[0];
			for (double s : SPEEDS) {
				if (s > cur + 0.01) { next = s; break; }
			}
			replay.setPlaybackSpeed(next);
			cfg.playbackSpeed = next;
			cfg.save();
			screen.showNotice("Playback speed: " + next + "x");
			return true;
		}
		if (ui.hit(vmx, vmy, 364, 211, 72, 22)) {
			if (isThisReplay) {
				boolean next = !replay.isFreeFlyEditor();
				replay.setFreeFlyEditor(next);
				replay.setPaused(next || replay.isPaused());
				screen.showNotice(next ? "Free Fly ON (WASD + Space/Shift)" : "Free Fly OFF");
			} else {
				screen.showNotice("Start the replay first to enable Free Fly", ThemeColors.STOP_BTN_BORDER);
			}
			return true;
		}
		if (ui.hitStepperLeft(428, 154, vmx, vmy, 211, 22)
				|| ui.hitStepperRight(428, 154, vmx, vmy, 211, 22)) {
			int cur = isThisReplay ? replay.getReplayRenderDistance() : Math.min(cfg.gameplayRenderDistance, 16);
			int delta = ui.hitStepperRight(428, 154, vmx, vmy, 211, 22) ? 2 : -2;
			int next = Math.max(2, Math.min(32, cur + delta));
			if (isThisReplay) {
				replay.setReplayRenderDistance(next);
			} else {
				cfg.gameplayRenderDistance = next;
				cfg.save();
			}
			screen.showNotice("Replay view distance: " + next + " chunks");
			return true;
		}

		if (ui.hit(vmx, vmy, 20, 314, 100, 22)) { screen.setTab(ReplayXScreen.Tab.CAMERA_EDITOR); return true; }
		if (ui.hit(vmx, vmy, 126, 314, 112, 22)) { screen.setTab(ReplayXScreen.Tab.RENDER_STUDIO); return true; }
		if (ui.hit(vmx, vmy, 244, 314, 116, 22)) {
			ReplayXUi.openPath(e.directory);
			screen.showNotice("Opened replay folder");
			return true;
		}
		if (ui.hit(vmx, vmy, 366, 314, 106, 22)) {
			CameraPath cp = isThisReplay ? replay.getCameraPath() : CameraPath.load(e.directory);
			cp.save(e.directory);
			screen.showNotice("Camera path saved (" + cp.keyframes.size() + " keyframes)");
			return true;
		}
		if (ui.hit(vmx, vmy, 478, 314, 100, 22)) { screen.setTab(ReplayXScreen.Tab.RECORDINGS); return true; }
		return false;
	}

	@Override
	public void release(ReplayXUi ui, double vmx, double vmy, int button) {
		draggingTimeline = false;
	}

	@Override
	public boolean drag(ReplayXUi ui, double vmx, double vmy, int button) {
		if (draggingTimeline && button == 0) {
			ReplayStorage.ReplayEntry e = activeEntry(ui.screen);
			if (e != null) {
				ReplayManager replay = ReplayManager.get();
				boolean isThisReplay = replay.isReplaying()
						&& replay.getSelectedEntry() != null
						&& replay.getSelectedEntry().directory.equals(e.directory);
				seekFromMouse(ui.screen, e, vmx, isThisReplay);
			}
			return true;
		}
		return false;
	}

	private void seekFromMouse(ReplayXScreen screen, ReplayStorage.ReplayEntry e, double vmx, boolean isThisReplay) {
		double f = Math.max(0.0, Math.min(1.0, (vmx - TRACK_X - 2) / (TRACK_W - 4)));
		double tick = f * totalTicks(screen, e);
		seekTo(screen, e, isThisReplay, tick);
	}

	private void seekTo(ReplayXScreen screen, ReplayStorage.ReplayEntry e, boolean isThisReplay, double tick) {
		int total = totalTicks(screen, e);
		tick = Math.max(0, Math.min(total - 1, tick));
		if (isThisReplay) {
			ReplayManager.get().seekToTick(tick);
		} else {
			scrubTick = tick;
		}
	}

	private static boolean startReplay(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		ModConfig cfg = ModConfig.get();
		ReplayManager replay = ReplayManager.get();
		if (replay.startReplay(e, cfg.gameplayRenderDistance)) {
			replay.setPlaybackSpeed(cfg.playbackSpeed);
			screen.showNotice("Loading " + safeName(e));
			return true;
		}
		screen.showNotice("Failed to load replay", ThemeColors.STOP_BTN_BORDER);
		return false;
	}

	private static String safeName(ReplayStorage.ReplayEntry e) {
		return e.metadata.name != null && !e.metadata.name.isBlank()
				? e.metadata.name : "Replay " + TabCommon.dateFromMs(e.metadata.createdAtMs);
	}
}
