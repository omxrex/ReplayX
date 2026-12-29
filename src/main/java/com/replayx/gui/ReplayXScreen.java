package com.replayx.gui;

import com.replayx.ReplayXClient;
import com.replayx.config.ModConfig;
import com.replayx.gui.tabs.CameraEditorTab;
import com.replayx.gui.tabs.RecordingsTab;
import com.replayx.gui.tabs.RenderingStudioTab;
import com.replayx.gui.tabs.ReplayViewerTab;
import com.replayx.gui.tabs.SettingsTab;
import com.replayx.gui.tabs.TabPanel;
import com.replayx.recording.ReplayStorage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ReplayX main hub — a modern dark interface with five real, functional sections:
 * Recordings · Replay Viewer · Camera Editor · Rendering Studio · Settings.
 * Drawn entirely with Minecraft 26.2's GuiGraphicsExtractor, with eased tab transitions.
 */
public final class ReplayXScreen extends Screen {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final Identifier ICON_PLAY = UiDrawHelper.tex("icon_play_purple");

	public enum Tab { RECORDINGS, REPLAY_VIEWER, CAMERA_EDITOR, RENDER_STUDIO, SETTINGS }

	private static final Tab[] TAB_ORDER = Tab.values();
	private static final String[] TAB_LABELS = {"Recordings", "Replay Viewer", "Camera Editor", "Rendering Studio", "Settings"};

	private final Screen parent;
	private final Map<Tab, TabPanel> panels = new LinkedHashMap<>();
	private Tab activeTab;
	private Tab previousTab = null;
	private long transitionStartMs = 0L;
	private long openTimeMs = System.currentTimeMillis();
	private float scale = 1.0f;
	private float originX = 0.0f;
	private float originY = 0.0f;

	private String notice = "";
	private int noticeColor = ThemeColors.TEXT_ACCENT;
	private long noticeUntilMs = 0L;

	private ReplayStorage.ReplayEntry selectedEntry = null;
	private String focusedTextField = "";

	public ReplayXScreen(Screen parent, Tab initialTab) {
		super(Component.literal("ReplayX"));
		this.parent = parent;
		this.activeTab = initialTab != null ? initialTab : parseTab(ModConfig.get().selectedTab);
		panels.put(Tab.RECORDINGS, new RecordingsTab());
		panels.put(Tab.REPLAY_VIEWER, new ReplayViewerTab());
		panels.put(Tab.CAMERA_EDITOR, new CameraEditorTab());
		panels.put(Tab.RENDER_STUDIO, new RenderingStudioTab());
		panels.put(Tab.SETTINGS, new SettingsTab());
	}

	public static ReplayXScreen open(Screen parent) {
		return new ReplayXScreen(parent, null);
	}

	public static ReplayXScreen open(Screen parent, Tab tab) {
		return new ReplayXScreen(parent, tab);
	}

	private static Tab parseTab(String name) {
		try {
			return Tab.valueOf(name);
		} catch (Exception ignored) {
			return Tab.RECORDINGS;
		}
	}

	@Override
	protected void init() {
		super.init();
		updateTransform();
		if (this.minecraft != null && selectedEntry == null) {
			List<ReplayStorage.ReplayEntry> list = ReplayStorage.listReplays(this.minecraft.gameDirectory.toPath());
			String lastId = ModConfig.get().lastSelectedReplayId;
			for (ReplayStorage.ReplayEntry e : list) {
				if (e.metadata.id.equals(lastId)) {
					selectedEntry = e;
					break;
				}
			}
		}
	}

	@Override
	public boolean isPauseScreen() { return false; }

	private void updateTransform() {
		float maxW = Math.max(120, this.width - 12);
		float maxH = Math.max(120, this.height - 12);
		this.scale = Math.min(maxW / ReplayXUi.VW, maxH / ReplayXUi.VH);
		this.scale = Math.max(0.45f, Math.min(2.0f, this.scale));
		this.originX = (this.width - ReplayXUi.VW * this.scale) / 2.0f;
		this.originY = (this.height - ReplayXUi.VH * this.scale) / 2.0f;
	}

	public void showNotice(String msg) { showNotice(msg, ThemeColors.TEXT_ACCENT); }

	public void showNotice(String msg, int color) {
		this.notice = msg;
		this.noticeColor = color;
		this.noticeUntilMs = System.currentTimeMillis() + 3200L;
		LOGGER.info("ReplayX UI: {}", msg);
	}

	public ReplayStorage.ReplayEntry getSelectedEntry() { return selectedEntry; }

	public void setSelectedEntry(ReplayStorage.ReplayEntry entry) {
		this.selectedEntry = entry;
		ModConfig cfg = ModConfig.get();
		cfg.lastSelectedReplayId = entry != null ? entry.metadata.id : "";
		cfg.save();
	}

	public net.minecraft.client.Minecraft mc() {
		return net.minecraft.client.Minecraft.getInstance();
	}

	public Tab getActiveTab() { return activeTab; }

	public void setTab(Tab tab) {
		if (tab == activeTab) return;
		this.previousTab = activeTab;
		this.activeTab = tab;
		this.transitionStartMs = System.currentTimeMillis();
		this.focusedTextField = "";
		ModConfig cfg = ModConfig.get();
		cfg.selectedTab = tab.name();
		cfg.save();
	}

	public String getFocusedTextField() { return focusedTextField; }
	public void setFocusedTextField(String id) { this.focusedTextField = id == null ? "" : id; }

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, this.width, this.height, ThemeColors.BACKDROP_DIM);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		updateTransform();
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		double vmx = ui.toVx(mouseX);
		double vmy = ui.toVy(mouseY);

		g.pose().pushMatrix();
		g.pose().translate(originX, originY);
		g.pose().scale(scale, scale);

		// Outer glowing frame
		UiDrawHelper.drawGlowPanel(g, 0, 0, ReplayXUi.VW, ReplayXUi.VH, 7,
				ThemeColors.PANEL_BG_TOP, ThemeColors.PANEL_BG_BOTTOM,
				ThemeColors.OUTER_BORDER, true);

		// Header gradient
		UiDrawHelper.fillRoundedGradient(g, 1, 1, ReplayXUi.VW - 2, ReplayXUi.HEADER_H - 1, 6,
				ThemeColors.HEADER_BG_LEFT, ThemeColors.HEADER_BG_RIGHT);
		g.fill(1, ReplayXUi.HEADER_H, ReplayXUi.VW - 1, ReplayXUi.HEADER_H + 1, ThemeColors.OUTER_BORDER_LIGHT);

		// Icon + title + subtitle
		UiDrawHelper.drawGlowPanel(g, 11, 6, 32, 32, 5, 0xFF1A1238, 0xFF110B26, ThemeColors.ICON_BOX_BORDER, true);
		UiDrawHelper.drawIcon(g, ICON_PLAY, 18, 13, 18, 128);
		ui.text(g, "ReplayX", 51, 7, 1.70f, ThemeColors.TITLE_LIGHT, true);
		ui.text(g, "Minecraft 26.2 - Replay, Cinematic Camera & Shader-Enabled MP4 Rendering", 51.5f, 28.5f, 0.72f,
				ThemeColors.TEXT_SECONDARY, false);

		// Compact status badge top-right
		String status = com.replayx.recording.RecordingManager.get().isRecording() ? "RECORDING"
				: (com.replayx.render.VideoRenderManager.get().isRendering() ? "RENDERING"
				: (com.replayx.replay.ReplayManager.get().isReplaying() ? "REPLAY" : "IDLE"));
		int statusColor = com.replayx.recording.RecordingManager.get().isRecording() ? 0xFFFF8AA8
				: (com.replayx.render.VideoRenderManager.get().isRendering() ? 0xFFC593FF
				: ThemeColors.TEXT_ACCENT);
		int badgeW = 96;
		UiDrawHelper.drawGlowPanel(g, ReplayXUi.VW - badgeW - 10, 9, badgeW, 24, 4,
				ThemeColors.BADGE_BG, 0xEE0D081C, ThemeColors.BADGE_BORDER, false);
		ui.textCentered(g, status, ReplayXUi.VW - badgeW - 10, 17, badgeW, 0.85f, statusColor, false);

		// Animated tab strip
		int tabX = 8;
		int tabW = (ReplayXUi.VW - 16 - 4 * 5) / 5;
		for (int i = 0; i < TAB_ORDER.length; i++) {
			int x = tabX + i * (tabW + 5);
			boolean active = TAB_ORDER[i] == activeTab;
			boolean hov = ui.hit(vmx, vmy, x, ReplayXUi.TAB_Y, tabW, ReplayXUi.TAB_H);
			UiDrawHelper.drawGlowPanel(g, x, ReplayXUi.TAB_Y, tabW, ReplayXUi.TAB_H, 4,
					active ? 0xF533205A : (hov ? ThemeColors.BOTTOM_BTN_HOVER : ThemeColors.BOTTOM_BTN_BG),
					active ? 0xF0201240 : 0xF0110C22,
					active ? ThemeColors.OUTER_BORDER_LIGHT : (hov ? ThemeColors.ROW_BORDER_HOVER : ThemeColors.BOTTOM_BTN_BORDER),
					active);
			ui.textCentered(g, TAB_LABELS[i], x, ReplayXUi.TAB_Y + 8, tabW, 0.85f,
					active ? ThemeColors.TITLE_LIGHT : ThemeColors.TEXT_PRIMARY, active);
			if (active) {
				long elapsed = System.currentTimeMillis() - transitionStartMs;
				float slide = easeOut(elapsed);
				int lineW = (int) Math.max(12, (tabW - 12) * slide);
				g.fill(x + (tabW - lineW) / 2, ReplayXUi.TAB_Y + ReplayXUi.TAB_H + 2,
						x + (tabW + lineW) / 2, ReplayXUi.TAB_Y + ReplayXUi.TAB_H + 4, ThemeColors.OUTER_BORDER_LIGHT);
			}
		}

		// Content area with smooth transition offset
		long elapsed = System.currentTimeMillis() - transitionStartMs;
		float slide = easeOut(elapsed);
		int dy = (int) ((1.0f - slide) * (previousTab != null && previousTab.ordinal() < activeTab.ordinal() ? 14 : -14));
		g.pose().pushMatrix();
		g.pose().translate(0, dy);
		TabPanel panel = panels.get(activeTab);
		if (panel != null) {
			panel.render(ui, g, vmx, vmy - dy, partialTick);
		}
		g.pose().popMatrix();

		// Toast notice
		if (System.currentTimeMillis() < noticeUntilMs && !notice.isEmpty()) {
			int tw = (int) Math.min(ReplayXUi.VW - 30, ui.textW(notice, 0.82f) + 26);
			int nx = (ReplayXUi.VW - tw) / 2;
			int ny = ReplayXUi.VH - 26;
			UiDrawHelper.drawGlowPanel(g, nx, ny, tw, 20, 4, 0xF21E1238, 0xF2100A22,
					ThemeColors.OUTER_BORDER_LIGHT, true);
			ui.textCentered(g, notice, nx, ny + 6, tw, 0.82f, noticeColor, false);
		} else {
			ui.textCentered(g, "Press " + currentKeyLabel() + " or ESC to close - ReplayX / Minecraft 26.2 / Fabric",
					0, ReplayXUi.VH - 13, ReplayXUi.VW, 0.72f, ThemeColors.TEXT_HINT, false);
		}

		g.pose().popMatrix();
	}

	private static float easeOut(long elapsedMs) {
		float t = Math.max(0.0f, Math.min(1.0f, elapsedMs / 260.0f));
		return 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
	}

	private static String currentKeyLabel() {
		String raw = ReplayXClient.OPEN_MENU_KEY != null
				? ReplayXClient.OPEN_MENU_KEY.getTranslatedKeyMessage().getString() : "F";
		return raw == null || raw.isEmpty() ? "F" : raw.toUpperCase();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		double vmx = ui.toVx(event.x());
		double vmy = ui.toVy(event.y());

		int tabX = 8;
		int tabW = (ReplayXUi.VW - 16 - 4 * 5) / 5;
		if (event.button() == 0 && vmy >= ReplayXUi.TAB_Y && vmy < ReplayXUi.TAB_Y + ReplayXUi.TAB_H) {
			for (int i = 0; i < TAB_ORDER.length; i++) {
				if (ui.hit(vmx, vmy, tabX + i * (tabW + 5), ReplayXUi.TAB_Y, tabW, ReplayXUi.TAB_H)) {
					setTab(TAB_ORDER[i]);
					return true;
				}
			}
		}

		TabPanel panel = panels.get(activeTab);
		if (panel != null && panel.click(ui, vmx, vmy, event.button())) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		TabPanel panel = panels.get(activeTab);
		if (panel != null) {
			panel.release(ui, ui.toVx(event.x()), ui.toVy(event.y()), event.button());
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		TabPanel panel = panels.get(activeTab);
		if (panel != null && panel.drag(ui, ui.toVx(event.x()), ui.toVy(event.y()), event.button())) {
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		TabPanel panel = panels.get(activeTab);
		if (panel != null && panel.scroll(ui, ui.toVx(mouseX), ui.toVy(mouseY), scrollY)) {
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
			if (!focusedTextField.isEmpty()) {
				setFocusedTextField("");
				return true;
			}
			this.onClose();
			return true;
		}
		if (ReplayXClient.OPEN_MENU_KEY != null
				&& ReplayXClient.OPEN_MENU_KEY.matches(event) && focusedTextField.isEmpty()) {
			this.onClose();
			return true;
		}
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		TabPanel panel = panels.get(activeTab);
		return (panel != null && panel.key(ui, event)) || super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		ReplayXUi ui = new ReplayXUi(this, scale, originX, originY);
		TabPanel panel = panels.get(activeTab);
		return (panel != null && panel.charTyped(ui, event)) || super.charTyped(event);
	}

	@Override
	public void tick() {
		super.tick();
		for (TabPanel panel : panels.values()) panel.tick();
	}

	@Override
	public void onClose() {
		if (this.minecraft != null && parent != null) {
			this.minecraft.gui.setScreen(parent);
		} else if (this.minecraft != null) {
			this.minecraft.gui.setScreen(null);
		}
	}
}
