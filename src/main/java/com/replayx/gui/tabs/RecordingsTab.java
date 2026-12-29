package com.replayx.gui.tabs;

import com.replayx.config.ModConfig;
import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayXUi;
import com.replayx.gui.ThemeColors;
import com.replayx.gui.UiDrawHelper;
import com.replayx.recording.RecordingManager;
import com.replayx.recording.ReplayMetadata;
import com.replayx.recording.ReplayStorage;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.io.IOException;
import java.util.List;

/** Section 1 — Start/stop real recording and manage saved replay files. */
public final class RecordingsTab implements TabPanel {
	private static final int ROW_Y = 156;
	private static final int ROW_H = 38;
	private static final int ROW_GAP = 4;
	private static final int MAX_VISIBLE = 4;

	private int scroll = 0;
	private String confirmDeleteId = "";
	private long confirmDeleteUntil = 0L;
	private String renameId = "";
	private final StringBuilder renameBuf = new StringBuilder();
	private List<ReplayStorage.ReplayEntry> cached = List.of();
	private long lastRefreshMs = 0L;

	@Override
	public String id() { return "RECORDINGS"; }

	private static final String RENAME_FIELD = "recordings.rename";

	private void refresh(ReplayXScreen screen) {
		long now = System.currentTimeMillis();
		if (now - lastRefreshMs < 900L) return;
		refreshNow(screen);
	}

	private void refreshNow(ReplayXScreen screen) {
		lastRefreshMs = System.currentTimeMillis();
		cached = ReplayStorage.listReplays(screen.mc().gameDirectory.toPath());
		if (screen.getSelectedEntry() != null) {
			String selId = screen.getSelectedEntry().metadata.id;
			for (ReplayStorage.ReplayEntry e : cached) {
				if (e.metadata.id.equals(selId)) {
					screen.setSelectedEntry(e);
					break;
				}
			}
		}
	}

	@Override
	public void render(ReplayXUi ui, GuiGraphicsExtractor g, double vmx, double vmy, float partialTick) {
		ModConfig cfg = ModConfig.get();
		RecordingManager rec = RecordingManager.get();
		refresh(ui.screen);

		// --- Recording control card ---
		UiDrawHelper.drawGlowPanel(g, 10, 82, 580, 52, 5,
				ThemeColors.CARD_BG, 0xEE100C20, ThemeColors.ROW_BORDER, false);

		boolean blink = (System.currentTimeMillis() % 1000L) < 550L;
		UiDrawHelper.drawCircle(g, 22, 98, 4,
				rec.isRecording() ? (blink ? ThemeColors.STATUS_REC_DOT : 0xFF78243F) : ThemeColors.TOGGLE_OFF_BORDER);
		String status = rec.isRecording()
				? "RECORDING  " + rec.getMaxCapturedRadius() + " chunks - "
						+ TabCommon.timeFromTicks(rec.getDurationTicks()) + " - "
						+ com.replayx.render.VideoRenderSettings.formatBytes(rec.getStorageUsedBytes())
				: "IDLE - Ready to record your world";
		ui.text(g, status, 33, 92, 0.92f, rec.isRecording() ? 0xFFFFD2DE : ThemeColors.TEXT_PRIMARY, false);
		String detail = rec.isRecording()
				? rec.getActiveMessage()
				: "Records up to " + cfg.recordingDistance + " chunks at " + cfg.gameplayRenderDistance + "ch gameplay view";
		ui.text(g, detail, 33, 106, 0.72f, ThemeColors.TEXT_SECONDARY, false);

		boolean startHov = ui.button(g, rec.isRecording() ? "Stop & Save" : "Start Recording",
				392, 88, 100, 22, vmx, vmy, rec.isRecording() ? ReplayXUi.Style.DANGER : ReplayXUi.Style.PRIMARY);
		boolean folderHov = ui.button(g, "Open Folder", 498, 88, 82, 22, vmx, vmy, ReplayXUi.Style.NORMAL);

		ui.stepper(g, "Record Radius", cfg.recordingDistance, ModConfig.MIN_DISTANCE, ModConfig.MAX_DISTANCE,
				16, 114, 172, 17, vmx, vmy);
		ui.toggle(g, "Auto-Record", 194, 114, 110, 17, cfg.autoRecord, vmx, vmy);
		ui.stepper(g, "Gameplay View", cfg.gameplayRenderDistance, ModConfig.MIN_DISTANCE, ModConfig.MAX_DISTANCE,
				310, 114, 172, 17, vmx, vmy);

		// --- Saved replays section ---
		ui.text(g, "Saved Replays (" + cached.size() + ")", 14, 139, 0.95f, ThemeColors.TITLE_LIGHT, true);
		if (!renameId.isEmpty()) {
			int fx = 185, fy = 137, fw = 300, fh = 18;
			ui.textField(g, RENAME_FIELD, renameBuf.toString(), "New replay name...",
					fx, fy, fw, fh, ui.screen.getFocusedTextField().equals(RENAME_FIELD), vmx, vmy);
			ui.button(g, "Save", 490, 137, 46, 18, vmx, vmy, ReplayXUi.Style.PRIMARY);
			ui.button(g, "Cancel", 540, 137, 46, 18, vmx, vmy, ReplayXUi.Style.NORMAL);
		} else {
			ui.text(g, "Click a row to select - Play to watch - Render to export MP4",
					162, 141, 0.74f, ThemeColors.TEXT_SECONDARY, false);
		}

		int maxScroll = Math.max(0, cached.size() - MAX_VISIBLE);
		scroll = Math.max(0, Math.min(maxScroll, scroll));
		if (cached.isEmpty()) {
			UiDrawHelper.drawGlowPanel(g, 12, ROW_Y, 576, 170, 5,
					ThemeColors.ABOUT_BG, 0xEE0D091B, ThemeColors.ROW_BORDER, false);
			ui.textCentered(g, "No replays yet", 12, ROW_Y + 58, 576, 1.15f, ThemeColors.TITLE_LIGHT, true);
			ui.textCentered(g, "Press Start Recording while in a world, then Stop & Save to create your first replay.",
					12, ROW_Y + 82, 576, 0.82f, ThemeColors.TEXT_SECONDARY, false);
		}

		for (int i = 0; i < MAX_VISIBLE && scroll + i < cached.size(); i++) {
			ReplayStorage.ReplayEntry e = cached.get(scroll + i);
			int y = ROW_Y + i * (ROW_H + ROW_GAP);
			boolean selected = ui.screen.getSelectedEntry() != null
					&& ui.screen.getSelectedEntry().metadata.id.equals(e.metadata.id);
			boolean hov = ui.hit(vmx, vmy, 12, y, 576, ROW_H);
			UiDrawHelper.drawGlowPanel(g, 12, y, 576, ROW_H, 4,
					selected ? 0xF4251844 : (hov ? ThemeColors.CARD_BG_HOVER : ThemeColors.CARD_BG),
					0xEE100C20,
					selected ? ThemeColors.OUTER_BORDER_LIGHT : (hov ? ThemeColors.ROW_BORDER_HOVER : ThemeColors.ROW_BORDER),
					selected);

			ReplayMetadata m = e.metadata;
			String name = m.name != null && !m.name.isBlank() ? m.name : "Replay " + TabCommon.dateFromMs(m.createdAtMs);
			ui.text(g, name, 22, y + 5, 0.92f, ThemeColors.TEXT_PRIMARY, false);
			if (ui.textW(name, 0.92f) > 350) {
				while (name.length() > 6 && ui.textW(name, 0.92f) > 350) name = name.substring(0, name.length() - 1);
				ui.text(g, name + "...", 22, y + 5, 0.92f, ThemeColors.TEXT_PRIMARY, false);
			}
			ui.text(g, m.formattedDuration() + " - " + safe(m.dimension) + " - " + m.recordedChunksCount
							+ " chunks (" + m.maxCapturedRadius + "ch) - " + m.formattedStorage()
							+ " - " + TabCommon.dateFromMs(m.createdAtMs),
					22, y + 21, 0.72f, ThemeColors.TEXT_SECONDARY, false);

			ui.button(g, "Play", 390, y + 10, 44, 18, vmx, vmy, ReplayXUi.Style.PRIMARY);
			ui.button(g, "Render", 438, y + 10, 50, 18, vmx, vmy, ReplayXUi.Style.NORMAL);
			ui.button(g, "Rename", 492, y + 10, 44, 18, vmx, vmy, ReplayXUi.Style.NORMAL);
			boolean confirm = confirmDeleteId.equals(m.id) && System.currentTimeMillis() < confirmDeleteUntil;
			ui.button(g, confirm ? "Confirm?" : "Delete", 540, y + 10, 44, 18, vmx, vmy, ReplayXUi.Style.DANGER);
		}

		if (cached.size() > MAX_VISIBLE) {
			ui.text(g, "Scroll wheel: ^ / v  (" + (scroll + 1) + "-" + Math.min(cached.size(), scroll + MAX_VISIBLE)
							+ " of " + cached.size() + ")",
					14, ROW_Y + 4 * (ROW_H + ROW_GAP) + 3, 0.72f, ThemeColors.TEXT_HINT, false);
		}
		ui.text(g, "Storage: " + ReplayStorage.getRecordingsRoot(ui.mc.gameDirectory.toPath()),
				14, 338, 0.70f, ThemeColors.TEXT_HINT, false);
	}

	@Override
	public boolean click(ReplayXUi ui, double vmx, double vmy, int button) {
		if (button != 0) return false;
		ModConfig cfg = ModConfig.get();
		RecordingManager rec = RecordingManager.get();
		ReplayXScreen screen = ui.screen;

		// Start / Stop
		if (ui.hit(vmx, vmy, 392, 88, 100, 22)) {
			if (rec.isRecording()) {
				rec.stopRecording();
				refreshNow(screen);
				screen.showNotice("Recording saved to replays");
			} else {
				if (screen.mc().level == null) {
					screen.showNotice("Join a world first to start recording", ThemeColors.STOP_BTN_BORDER);
				} else {
					rec.startRecording();
					screen.showNotice("Recording started (" + cfg.recordingDistance + " chunks)");
				}
			}
			return true;
		}
		if (ui.hit(vmx, vmy, 498, 88, 82, 22)) {
			ReplayXUi.openPath(ReplayStorage.getRecordingsRoot(screen.mc().gameDirectory.toPath()));
			screen.showNotice("Opened recordings folder");
			return true;
		}
		if (ui.hitStepperLeft(16, 172, vmx, vmy, 114, 17)) {
			cfg.recordingDistance = Math.max(ModConfig.MIN_DISTANCE, cfg.recordingDistance - 2);
			cfg.save();
			return true;
		}
		if (ui.hitStepperRight(16, 172, vmx, vmy, 114, 17)) {
			cfg.recordingDistance = Math.min(ModConfig.MAX_DISTANCE, cfg.recordingDistance + 2);
			cfg.save();
			return true;
		}
		if (ui.hit(vmx, vmy, 194, 114, 110, 17)) {
			cfg.autoRecord = !cfg.autoRecord;
			cfg.save();
			screen.showNotice("Auto-Record " + (cfg.autoRecord ? "ON" : "OFF"));
			return true;
		}
		if (ui.hitStepperLeft(310, 172, vmx, vmy, 114, 17)) {
			cfg.gameplayRenderDistance = Math.max(ModConfig.MIN_DISTANCE, cfg.gameplayRenderDistance - 1);
			com.replayx.recording.RecordingManager.get().applyGameplayRenderDistanceNow();
			cfg.save();
			return true;
		}
		if (ui.hitStepperRight(310, 172, vmx, vmy, 114, 17)) {
			cfg.gameplayRenderDistance = Math.min(ModConfig.MAX_DISTANCE, cfg.gameplayRenderDistance + 1);
			com.replayx.recording.RecordingManager.get().applyGameplayRenderDistanceNow();
			cfg.save();
			return true;
		}

		// Rename form
		if (!renameId.isEmpty()) {
			if (TabCommon.clickField(screen, RENAME_FIELD, ui, vmx, vmy, 185, 137, 300, 18)) return true;
			if (ui.hit(vmx, vmy, 490, 137, 46, 18)) {
				commitRename(screen);
				return true;
			}
			if (ui.hit(vmx, vmy, 540, 137, 46, 18)) {
				renameId = "";
				screen.setFocusedTextField("");
				return true;
			}
		}

		refresh(screen);
		for (int i = 0; i < MAX_VISIBLE && scroll + i < cached.size(); i++) {
			ReplayStorage.ReplayEntry e = cached.get(scroll + i);
			int y = ROW_Y + i * (ROW_H + ROW_GAP);
			if (!ui.hit(vmx, vmy, 12, y, 576, ROW_H)) continue;
			screen.setSelectedEntry(e);
			if (ui.hit(vmx, vmy, 390, y + 10, 44, 18)) {
				startPlayback(screen, e);
				return true;
			}
			if (ui.hit(vmx, vmy, 438, y + 10, 50, 18)) {
				screen.setTab(ReplayXScreen.Tab.RENDER_STUDIO);
				screen.showNotice("Selected for Rendering Studio");
				return true;
			}
			if (ui.hit(vmx, vmy, 492, y + 10, 44, 18)) {
				renameId = e.metadata.id;
				renameBuf.setLength(0);
				renameBuf.append(e.metadata.name != null ? e.metadata.name : "");
				screen.setFocusedTextField(RENAME_FIELD);
				return true;
			}
			if (ui.hit(vmx, vmy, 540, y + 10, 44, 18)) {
				if (confirmDeleteId.equals(e.metadata.id) && System.currentTimeMillis() < confirmDeleteUntil) {
					if (ReplayStorage.deleteReplay(e.directory)) {
						if (screen.getSelectedEntry() != null
								&& screen.getSelectedEntry().metadata.id.equals(e.metadata.id)) {
							screen.setSelectedEntry(null);
						}
						confirmDeleteId = "";
						refreshNow(screen);
						screen.showNotice("Replay deleted");
					} else {
						screen.showNotice("Could not delete replay", ThemeColors.STOP_BTN_BORDER);
					}
				} else {
					confirmDeleteId = e.metadata.id;
					confirmDeleteUntil = System.currentTimeMillis() + 3500L;
					screen.showNotice("Click Delete again to confirm", ThemeColors.STOP_BTN_BORDER);
				}
				return true;
			}
			return true;
		}
		return false;
	}

	private void commitRename(ReplayXScreen screen) {
		String newName = renameBuf.toString().trim();
		if (!newName.isEmpty()) {
			for (ReplayStorage.ReplayEntry e : cached) {
				if (e.metadata.id.equals(renameId)) {
					e.metadata.name = newName;
					try {
						ReplayStorage.writeMetadata(e.directory, e.metadata);
						refreshNow(screen);
						screen.setSelectedEntry(e);
						screen.showNotice("Replay renamed");
					} catch (IOException ex) {
						screen.showNotice("Failed to save name", ThemeColors.STOP_BTN_BORDER);
					}
					break;
				}
			}
		}
		renameId = "";
		screen.setFocusedTextField("");
	}

	private static void startPlayback(ReplayXScreen screen, ReplayStorage.ReplayEntry e) {
		ModConfig cfg = ModConfig.get();
		ReplayManager replay = ReplayManager.get();
		if (replay.startReplay(e, cfg.gameplayRenderDistance)) {
			replay.setPlaybackSpeed(cfg.playbackSpeed);
			screen.showNotice("Loading replay: " + e.metadata.name);
			screen.mc().gui.setScreen(null);
		} else {
			screen.showNotice("Failed to load replay", ThemeColors.STOP_BTN_BORDER);
		}
	}

	@Override
	public boolean scroll(ReplayXUi ui, double vmx, double vmy, double delta) {
		if (delta > 0) scroll++;
		else if (delta < 0) scroll--;
		return true;
	}

	@Override
	public boolean charTyped(ReplayXUi ui, CharacterEvent event) {
		return TabCommon.typeInto(ui.screen, RENAME_FIELD, renameBuf, 48, event, null);
	}

	@Override
	public boolean key(ReplayXUi ui, KeyEvent event) {
		if (RENAME_FIELD.equals(ui.screen.getFocusedTextField())
				&& event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN) {
			commitRename(ui.screen);
			return true;
		}
		return TabCommon.typeInto(ui.screen, RENAME_FIELD, renameBuf, 48, null, event);
	}

	private static String safe(String s) {
		return s == null || s.isBlank() ? "overworld" : s;
	}
}
