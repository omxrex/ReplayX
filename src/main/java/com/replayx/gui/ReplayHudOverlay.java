package com.replayx.gui;

import com.replayx.recording.RecordingManager;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Minimal, unobtrusive HUD pill rendered only while actively recording or replaying.
 * Never clutters normal gameplay when idle.
 */
public final class ReplayHudOverlay {
	private ReplayHudOverlay() {
	}

	public static void render(GuiGraphicsExtractor g, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.gui.screen() instanceof ReplayXScreen) {
			return;
		}

		RecordingManager rec = RecordingManager.get();
		ReplayManager replay = ReplayManager.get();

		if (rec.isRecording()) {
			String text = "REC  " + rec.getMaxCapturedRadius() + "ch  |  " + formatDuration(rec.getDurationTicks());
			int w = mc.font.width(text) + 22;
			int x = 8, y = 8;
			UiDrawHelper.fillRoundedRect(g, x, y, w, 16, 4, 0xCC110B22);
			UiDrawHelper.drawRoundedBorder(g, x, y, w, 16, 4, 0xCCAB6CFF);
			boolean blink = (System.currentTimeMillis() % 1000L) < 550L;
			UiDrawHelper.drawCircle(g, x + 9, y + 8, 3, blink ? ThemeColors.STATUS_REC_DOT : 0xFF7A2240);
			g.text(mc.font, text, x + 16, y + 4, 0xFFF5F1FC, false);
		} else if (replay.isReplaying()) {
			String state = replay.isPaused() ? "PAUSED" : "REPLAY";
			String text = state + "  " + formatDuration(replay.getCurrentTick()) + " / " + formatDuration(replay.getTotalTicks())
					+ "  |  " + replay.getReplayRenderDistance() + "ch  |  [F] Menu";
			int w = mc.font.width(text) + 18;
			int x = (g.guiWidth() - w) / 2;
			int y = 8;
			UiDrawHelper.fillRoundedRect(g, x, y, w, 17, 4, 0xD8110B22);
			UiDrawHelper.drawRoundedBorder(g, x, y, w, 17, 4, ThemeColors.OUTER_BORDER_LIGHT);
			g.text(mc.font, text, x + 9, y + 5, ThemeColors.TITLE_LIGHT, false);
		}
	}

	private static String formatDuration(int ticks) {
		int s = Math.max(0, ticks / 20);
		return String.format("%d:%02d", s / 60, s % 60);
	}
}
