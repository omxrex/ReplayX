package com.replayx.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.nio.file.Path;

/**
 * Shared virtual-space drawing context and widget primitives for every ReplayX tab.
 * All drawing goes through Minecraft 26.2's GuiGraphicsExtractor (Blaze3D-native,
 * compatible with both OpenGL and Iris/Sodium pipelines).
 */
public final class ReplayXUi {
	public static final int VW = 600;
	public static final int VH = 360;
	public static final int HEADER_H = 44;
	public static final int TAB_Y = 50;
	public static final int TAB_H = 24;
	public static final int CONTENT_Y = 80;
	public static final int CONTENT_H = 272;

	public final ReplayXScreen screen;
	public final Minecraft mc;
	public final Font font;
	public final float scale;
	public final float originX;
	public final float originY;

	public ReplayXUi(ReplayXScreen screen, float scale, float originX, float originY) {
		this.screen = screen;
		this.mc = Minecraft.getInstance();
		this.font = this.mc.font;
		this.scale = scale;
		this.originX = originX;
		this.originY = originY;
	}

	public double toVx(double mx) { return (mx - originX) / scale; }
	public double toVy(double my) { return (my - originY) / scale; }
	public float sx(float vx) { return originX + vx * scale; }
	public float sy(float vy) { return originY + vy * scale; }

	public boolean hit(double vmx, double vmy, int x, int y, int w, int h) {
		return UiDrawHelper.hit(vmx, vmy, x, y, w, h);
	}

	public void text(GuiGraphicsExtractor g, String s, float x, float y, float size, int color, boolean shadow) {
		UiDrawHelper.drawScaledText(g, font, s, x, y, size, color, shadow);
	}

	public float textW(String s, float size) {
		return font.width(s) * size;
	}

	public void textCentered(GuiGraphicsExtractor g, String s, int x, int y, int w, float size, int color, boolean shadow) {
		text(g, s, x + (w - textW(s, size)) / 2.0f, y, size, color, shadow);
	}

	public void card(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hovered, boolean glow) {
		UiDrawHelper.drawGlowPanel(g, x, y, w, h, 5,
				hovered ? ThemeColors.CARD_BG_HOVER : ThemeColors.CARD_BG,
				hovered ? 0xF0160F2C : 0xEE100C20,
				hovered ? ThemeColors.ROW_BORDER_HOVER : ThemeColors.ROW_BORDER, glow);
	}

	public void section(GuiGraphicsExtractor g, int x, int y, int w, String title) {
		text(g, title, x + 3, y, 0.95f, ThemeColors.TITLE_LIGHT, true);
		g.fill(x + 3, y + 16, x + w - 3, y + 17, ThemeColors.DIVIDER_LINE);
	}

	/** Dark-themed button; returns true when hovered by the virtual mouse. */
	public boolean button(GuiGraphicsExtractor g, String label, int x, int y, int w, int h,
						  double vmx, double vmy, Style style, boolean enabled) {
		boolean hov = enabled && hit(vmx, vmy, x, y, w, h);
		int top, bot, brd;
		switch (style) {
			case PRIMARY -> {
				top = hov ? ThemeColors.START_BTN_HOVER_T : ThemeColors.START_BTN_TOP;
				bot = hov ? ThemeColors.START_BTN_HOVER_B : ThemeColors.START_BTN_BOT;
				brd = ThemeColors.START_BTN_BORDER;
			}
			case DANGER -> {
				top = hov ? 0xFFCC3B72 : ThemeColors.STOP_BTN_TOP;
				bot = hov ? 0xFF932450 : ThemeColors.STOP_BTN_BOT;
				brd = ThemeColors.STOP_BTN_BORDER;
			}
			default -> {
				top = hov ? ThemeColors.BOTTOM_BTN_HOVER : ThemeColors.BOTTOM_BTN_BG;
				bot = 0xF0110C22;
				brd = hov ? ThemeColors.OUTER_BORDER_LIGHT : ThemeColors.BOTTOM_BTN_BORDER;
			}
		}
		if (!enabled) {
			top = 0xFF1D1730;
			bot = 0xFF120E20;
			brd = 0x774C3670;
		}
		UiDrawHelper.drawGlowPanel(g, x, y, w, h, 4, top, bot, brd, hov && enabled);
		float size = Math.min(0.92f, (h - 5) / 9.0f);
		float tw = textW(label, size);
		if (tw > w - 8) size *= (w - 8) / tw;
		text(g, label, x + (w - textW(label, size)) / 2.0f, y + (h - 9 * size) / 2.0f,
				size, enabled ? 0xFFFFFFFF : ThemeColors.TEXT_SECONDARY, true);
		return hov;
	}

	public boolean button(GuiGraphicsExtractor g, String label, int x, int y, int w, int h,
						  double vmx, double vmy, Style style) {
		return button(g, label, x, y, w, h, vmx, vmy, style, true);
	}

	public void toggle(GuiGraphicsExtractor g, String label, int x, int y, int w, int h,
					   boolean on, double vmx, double vmy) {
		boolean hov = hit(vmx, vmy, x, y, w, h);
		UiDrawHelper.fillRoundedRect(g, x, y, w, h, 4, hov ? ThemeColors.CARD_BG_HOVER : ThemeColors.CARD_BG);
		UiDrawHelper.drawRoundedBorder(g, x, y, w, h, 4, hov ? ThemeColors.ROW_BORDER_HOVER : ThemeColors.ROW_BORDER);
		text(g, label, x + 9, y + (h - 8) / 2.0f - 1, 0.85f, ThemeColors.TEXT_PRIMARY, false);
		int tw = 42, th = 16;
		UiDrawHelper.drawToggle(g, font, x + w - tw - 7, y + (h - th) / 2, tw, th, on, hov);
	}

	/** Cycles through options on click, showing the current value in the middle box. */
	public void cycle(GuiGraphicsExtractor g, String label, String value, int x, int y, int w, int h,
					  double vmx, double vmy) {
		boolean hov = hit(vmx, vmy, x, y, w, h);
		UiDrawHelper.drawGlowPanel(g, x, y, w, h, 4,
				hov ? ThemeColors.CARD_BG_HOVER : ThemeColors.CARD_BG, 0xEE100C20,
				hov ? ThemeColors.OUTER_BORDER_LIGHT : ThemeColors.ROW_BORDER, false);
		text(g, label, x + 9, y + (h - 8) / 2.0f - 1, 0.85f, ThemeColors.TEXT_PRIMARY, false);
		int boxW = Math.min(140, Math.max(64, (int) textW(value, 0.85f) + 26));
		int boxX = x + w - boxW - 7;
		int boxY = y + (h - 18) / 2;
		UiDrawHelper.fillRoundedRect(g, boxX, boxY, boxW, 18, 3, ThemeColors.VALUE_BOX_BG);
		UiDrawHelper.drawRoundedBorder(g, boxX, boxY, boxW, 18, 3, hov ? ThemeColors.OUTER_BORDER_LIGHT : ThemeColors.VALUE_BOX_BORDER);
		UiDrawHelper.drawIcon(g, UiDrawHelper.tex("icon_chev_left"), boxX + 4, boxY + 5, 8, 64);
		UiDrawHelper.drawIcon(g, UiDrawHelper.tex("icon_chev_right"), boxX + boxW - 12, boxY + 5, 8, 64);
		textCentered(g, value, boxX + 12, boxY + 5, boxW - 24, 0.82f, ThemeColors.TEXT_ACCENT, false);
	}

	public void stepper(GuiGraphicsExtractor g, String label, int value, int min, int max,
						int x, int y, int w, int h, double vmx, double vmy) {
		boolean hov = hit(vmx, vmy, x, y, w, h);
		UiDrawHelper.drawGlowPanel(g, x, y, w, h, 4,
				hov ? ThemeColors.CARD_BG_HOVER : ThemeColors.CARD_BG, 0xEE100C20,
				hov ? ThemeColors.ROW_BORDER_HOVER : ThemeColors.ROW_BORDER, false);
		text(g, label, x + 9, y + (h - 8) / 2.0f - 1, 0.85f, ThemeColors.TEXT_PRIMARY, false);
		int aw = 16, ah = 16, vy = y + (h - ah) / 2;
		int rx = x + w - aw - 7;
		int lx = rx - aw - 34;
		boolean lHov = hit(vmx, vmy, lx, vy, aw, ah);
		boolean rHov = hit(vmx, vmy, rx, vy, aw, ah);
		UiDrawHelper.fillRoundedRect(g, lx, vy, aw, ah, 3, lHov ? ThemeColors.ARROW_BTN_HOVER : ThemeColors.ARROW_BTN_BG);
		UiDrawHelper.drawRoundedBorder(g, lx, vy, aw, ah, 3, ThemeColors.ARROW_BTN_BORDER);
		UiDrawHelper.drawIcon(g, UiDrawHelper.tex("icon_chev_left"), lx + 4, vy + 4, 8, 64);
		UiDrawHelper.fillRoundedRect(g, lx + aw + 2, vy, 30, ah, 3, ThemeColors.VALUE_BOX_BG);
		UiDrawHelper.drawRoundedBorder(g, lx + aw + 2, vy, 30, ah, 3, ThemeColors.VALUE_BOX_BORDER);
		textCentered(g, String.valueOf(value), lx + aw + 2, vy + 4, 30, 0.88f, ThemeColors.TEXT_ACCENT, false);
		UiDrawHelper.fillRoundedRect(g, rx, vy, aw, ah, 3, rHov ? ThemeColors.ARROW_BTN_HOVER : ThemeColors.ARROW_BTN_BG);
		UiDrawHelper.drawRoundedBorder(g, rx, vy, aw, ah, 3, ThemeColors.ARROW_BTN_BORDER);
		UiDrawHelper.drawIcon(g, UiDrawHelper.tex("icon_chev_right"), rx + 4, vy + 4, 8, 64);
	}

	public boolean hitStepperLeft(int x, int w, double vmx, double vmy, int y, int h) {
		int aw = 16, ah = 16, vy = y + (h - ah) / 2;
		int rx = x + w - aw - 7;
		int lx = rx - aw - 34;
		return hit(vmx, vmy, lx, vy, aw, ah);
	}

	public boolean hitStepperRight(int x, int w, double vmx, double vmy, int y, int h) {
		int aw = 16, ah = 16, vy = y + (h - ah) / 2;
		int rx = x + w - aw - 7;
		return hit(vmx, vmy, rx, vy, aw, ah);
	}

	public void progressBar(GuiGraphicsExtractor g, int x, int y, int w, int h, float progress) {
		UiDrawHelper.fillRoundedRect(g, x, y, w, h, 3, 0xFF0B0817);
		UiDrawHelper.drawRoundedBorder(g, x, y, w, h, 3, ThemeColors.VALUE_BOX_BORDER);
		int fill = (int) Math.max(0, Math.min(1, progress) * (w - 4));
		if (fill > 0) {
			UiDrawHelper.fillRoundedGradient(g, x + 2, y + 2, fill, h - 4, 2,
					ThemeColors.START_BTN_HOVER_T, ThemeColors.START_BTN_TOP);
		}
	}

	public void textField(GuiGraphicsExtractor g, String id, String value, String hint,
						  int x, int y, int w, int h, boolean focused, double vmx, double vmy) {
		boolean hov = hit(vmx, vmy, x, y, w, h);
		int bg = focused ? 0xFF1D1335 : (hov ? 0xFF171028 : 0xFF0B0817);
		int brd = focused ? ThemeColors.OUTER_BORDER_LIGHT : (hov ? ThemeColors.ROW_BORDER_HOVER : ThemeColors.VALUE_BOX_BORDER);
		UiDrawHelper.fillRoundedRect(g, x, y, w, h, 3, bg);
		UiDrawHelper.drawRoundedBorder(g, x, y, w, h, 3, brd);
		String shown = value.isEmpty() ? hint : value;
		int col = value.isEmpty() ? ThemeColors.TEXT_SECONDARY : ThemeColors.TEXT_PRIMARY;
		float size = 0.82f;
		String clipped = shown;
		while (textW(clipped, size) > w - 10 && clipped.length() > 1) {
			clipped = clipped.substring(clipped.length() - 1);
		}
		if (clipped != shown) clipped = "..." + clipped.substring(3);
		text(g, clipped, x + 5, y + (h - 9 * size) / 2.0f, size, col, false);
		if (focused && (System.currentTimeMillis() % 1000L) < 550L) {
			int cx = x + 5 + (int) Math.min(w - 8, textW(clipped, size));
			g.fill(cx, y + 3, cx + 1, y + h - 3, ThemeColors.OUTER_BORDER_LIGHT);
		}
	}

	public void icon(GuiGraphicsExtractor g, String name, int x, int y, int size) {
		UiDrawHelper.drawIcon(g, UiDrawHelper.tex(name), x, y, size, 128);
	}

	public static void openPath(Path path) {
		try {
			Util.getPlatform().openPath(path);
		} catch (Throwable ignored) {
		}
	}

	public enum Style { NORMAL, PRIMARY, DANGER }
}
