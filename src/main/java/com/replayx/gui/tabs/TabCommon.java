package com.replayx.gui.tabs;

import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayXUi;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;

/** Small shared helpers for text editing and formatting across ReplayX tabs. */
public final class TabCommon {
	private TabCommon() {
	}

	public static boolean clickField(ReplayXScreen screen, String fieldId, ReplayXUi ui,
									double vmx, double vmy, int x, int y, int w, int h) {
		if (ui.hit(vmx, vmy, x, y, w, h)) {
			screen.setFocusedTextField(fieldId);
			return true;
		}
		return false;
	}

	/** Returns true when the event was consumed by the currently focused text field. */
	public static boolean typeInto(ReplayXScreen screen, String fieldId, StringBuilder value,
								   int maxLen, CharacterEvent event, KeyEvent key) {
		if (!fieldId.equals(screen.getFocusedTextField())) return false;
		if (key != null) {
			if (key.key() == InputConstants.KEY_BACKSPACE) {
				if (value.length() > 0) value.deleteCharAt(value.length() - 1);
				return true;
			}
			if (key.key() == InputConstants.KEY_DELETE) {
				return true;
			}
			if (key.key() == InputConstants.KEY_ESCAPE || key.key() == InputConstants.KEY_RETURN) {
				screen.setFocusedTextField("");
				return key.key() == InputConstants.KEY_RETURN;
			}
		}
		if (event != null && value.length() < maxLen) {
			String s = event.codepointAsString();
			for (int i = 0; i < s.length() && value.length() < maxLen; i++) {
				char c = s.charAt(i);
				if (c >= 32 && c != 127) value.append(c);
			}
			return true;
		}
		return false;
	}

	public static String timeFromTicks(int ticks) {
		int total = Math.max(0, ticks / 20);
		return String.format("%d:%02d", total / 60, total % 60);
	}

	public static String formatCoords(double x, double y, double z) {
		return String.format("%.1f, %.1f, %.1f", x, y, z);
	}

	public static String dateFromMs(long ms) {
		if (ms <= 0L) return "Unknown";
		return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new java.util.Date(ms));
	}
}
