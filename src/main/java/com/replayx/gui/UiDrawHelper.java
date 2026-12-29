package com.replayx.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Low-overhead Blaze3D GUI drawing helpers (no raw OpenGL calls — works on 26.2 OpenGL & Vulkan backends).
 * Provides crisp rounded cards, multi-layer neon purple glow borders, pill toggles, and textured icons.
 */
public final class UiDrawHelper {
	private UiDrawHelper() {
	}

	public static Identifier tex(String name) {
		return Identifier.fromNamespaceAndPath("replayx", "textures/gui/" + name + ".png");
	}

	public static void fillRoundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
		if (w <= 0 || h <= 0) return;
		r = Math.max(0, Math.min(r, Math.min(w / 2, h / 2)));
		if (r <= 1) {
			g.fill(x, y, x + w, y + h, color);
			return;
		}
		// Center body
		g.fill(x + r, y, x + w - r, y + h, color);
		g.fill(x, y + r, x + r, y + h - r, color);
		g.fill(x + w - r, y + r, x + w, y + h - r, color);
		// Rounded corner scanlines (crisp pixel-aligned corners)
		for (int dy = 0; dy < r; dy++) {
			int dx = r - (int) Math.round(Math.sqrt(r * r - (r - dy - 0.5) * (r - dy - 0.5)));
			dx = Math.max(0, Math.min(r, dx));
			g.fill(x + dx, y + dy, x + r, y + dy + 1, color);
			g.fill(x + w - r, y + dy, x + w - dx, y + dy + 1, color);
			g.fill(x + dx, y + h - dy - 1, x + r, y + h - dy, color);
			g.fill(x + w - r, y + h - dy - 1, x + w - dx, y + h - dy, color);
		}
	}

	public static void fillRoundedGradient(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int topColor, int bottomColor) {
		if (w <= 0 || h <= 0) return;
		r = Math.max(0, Math.min(r, Math.min(w / 2, h / 2)));
		if (r <= 1) {
			g.fillGradient(x, y, x + w, y + h, topColor, bottomColor);
			return;
		}
		g.fillGradient(x + r, y, x + w - r, y + h, topColor, bottomColor);
		int sideTop = lerpColor(topColor, bottomColor, r / (float) h);
		int sideBot = lerpColor(topColor, bottomColor, (h - r) / (float) h);
		g.fillGradient(x, y + r, x + r, y + h - r, sideTop, sideBot);
		g.fillGradient(x + w - r, y + r, x + w, y + h - r, sideTop, sideBot);
		for (int dy = 0; dy < r; dy++) {
			int dx = r - (int) Math.round(Math.sqrt(r * r - (r - dy - 0.5) * (r - dy - 0.5)));
			dx = Math.max(0, Math.min(r, dx));
			int tc = lerpColor(topColor, bottomColor, dy / (float) h);
			int bc = lerpColor(topColor, bottomColor, (h - dy - 1) / (float) h);
			g.fill(x + dx, y + dy, x + r, y + dy + 1, tc);
			g.fill(x + w - r, y + dy, x + w - dx, y + dy + 1, tc);
			g.fill(x + dx, y + h - dy - 1, x + r, y + h - dy, bc);
			g.fill(x + w - r, y + h - dy - 1, x + w - dx, y + h - dy, bc);
		}
	}

	public static void drawRoundedBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
		if (w <= 2 || h <= 2) return;
		r = Math.max(0, Math.min(r, Math.min(w / 2, h / 2)));
		// Straight edges
		g.fill(x + r, y, x + w - r, y + 1, color);
		g.fill(x + r, y + h - 1, x + w - r, y + h, color);
		g.fill(x, y + r, x + 1, y + h - r, color);
		g.fill(x + w - 1, y + r, x + w, y + h - r, color);
		// Corner pixels
		int prevDx = r;
		for (int dy = 0; dy < r; dy++) {
			int dx = r - (int) Math.round(Math.sqrt(r * r - (r - dy - 0.5) * (r - dy - 0.5)));
			dx = Math.max(0, Math.min(r, dx));
			int spanStart = dx;
			int spanEnd = Math.max(dx + 1, prevDx);
			g.fill(x + spanStart, y + dy, x + spanEnd, y + dy + 1, color);
			g.fill(x + w - spanEnd, y + dy, x + w - spanStart, y + dy + 1, color);
			g.fill(x + spanStart, y + h - dy - 1, x + spanEnd, y + h - dy, color);
			g.fill(x + w - spanEnd, y + h - dy - 1, x + w - spanStart, y + h - dy, color);
			prevDx = dx;
		}
	}

	public static void drawGlowPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int topColor, int botColor, int borderColor, boolean strongGlow) {
		// Soft layered neon outer glow
		if (strongGlow) {
			drawRoundedBorder(g, x - 3, y - 3, w + 6, h + 6, r + 3, withAlpha(borderColor, 0x16));
			drawRoundedBorder(g, x - 2, y - 2, w + 4, h + 4, r + 2, withAlpha(borderColor, 0x2E));
		}
		drawRoundedBorder(g, x - 1, y - 1, w + 2, h + 2, r + 1, withAlpha(borderColor, strongGlow ? 0x58 : 0x36));
		fillRoundedGradient(g, x, y, w, h, r, topColor, botColor);
		drawRoundedBorder(g, x, y, w, h, r, borderColor);
		// Subtle top specular highlight matching the glowing purple frame
		g.fill(x + r + 1, y + 1, x + w - r - 1, y + 2, withAlpha(0xFFE0BAFF, strongGlow ? 0x40 : 0x20));
	}

	public static void drawIcon(GuiGraphicsExtractor g, Identifier texture, int x, int y, int drawSize, int texSize) {
		g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, drawSize, drawSize, texSize, texSize, texSize, texSize);
	}

	public static void drawTexture(GuiGraphicsExtractor g, Identifier texture, int x, int y, int w, int h, int texW, int texH) {
		g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, w, h, texW, texH, texW, texH);
	}

	public static void drawToggle(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, boolean on, boolean hovered) {
		int bgTop = on ? (hovered ? 0xFFB078FF : ThemeColors.TOGGLE_ON_BG_TOP) : (hovered ? 0xFF28203F : ThemeColors.TOGGLE_OFF_BG);
		int bgBot = on ? (hovered ? 0xFF8B4FE8 : ThemeColors.TOGGLE_ON_BG) : (hovered ? 0xFF201835 : 0xFF130F21);
		int border = on ? ThemeColors.TOGGLE_ON_BORDER : (hovered ? 0xFF8C64C4 : ThemeColors.TOGGLE_OFF_BORDER);

		if (on) {
			drawRoundedBorder(g, x - 1, y - 1, w + 2, h + 2, 4, withAlpha(0xFFC084FF, 0x44));
		}
		fillRoundedGradient(g, x, y, w, h, 3, bgTop, bgBot);
		drawRoundedBorder(g, x, y, w, h, 3, border);

		int knobW = h - 4;
		int knobH = h - 4;
		int knobX = on ? (x + w - knobW - 2) : (x + 2);
		int knobY = y + 2;
		fillRoundedRect(g, knobX, knobY, knobW, knobH, 2, ThemeColors.TOGGLE_KNOB);

		String label = on ? "ON" : "OFF";
		int textW = font.width(label);
		int tx = on ? (x + (w - knobW - 2 - textW) / 2 + 1) : (x + knobW + 2 + (w - knobW - 2 - textW) / 2);
		int ty = y + (h - 7) / 2;
		g.text(font, label, tx, ty, on ? 0xFFFFFFFF : ThemeColors.TEXT_PRIMARY, false);
	}

	public static void drawCircle(GuiGraphicsExtractor g, int cx, int cy, int radius, int color) {
		for (int dy = -radius; dy <= radius; dy++) {
			int dx = (int) Math.floor(Math.sqrt(radius * radius - dy * dy) + 0.35);
			g.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
		}
	}

	public static void drawScaledText(GuiGraphicsExtractor g, Font font, String text, float x, float y, float scale, int color, boolean shadow) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(scale, scale);
		g.text(font, text, 0, 0, color, shadow);
		g.pose().popMatrix();
	}

	public static int withAlpha(int color, int alpha) {
		return ((alpha & 0xFF) << 24) | (color & 0x00FFFFFF);
	}

	public static int lerpColor(int c1, int c2, float t) {
		t = Math.max(0.0f, Math.min(1.0f, t));
		int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
		int a2 = (c2 >>> 24) & 0xFF, r2 = (c2 >>> 16) & 0xFF, g2 = (c2 >>> 8) & 0xFF, b2 = c2 & 0xFF;
		int a = (int) (a1 + (a2 - a1) * t);
		int r = (int) (r1 + (r2 - r1) * t);
		int g = (int) (g1 + (g2 - g1) * t);
		int b = (int) (b1 + (b2 - b1) * t);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	public static boolean hit(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}
}
