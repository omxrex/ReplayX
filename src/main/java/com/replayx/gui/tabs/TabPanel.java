package com.replayx.gui.tabs;

import com.replayx.gui.ReplayXUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/** A single functional section of the ReplayX hub interface. */
public interface TabPanel {
	String id();

	void render(ReplayXUi ui, GuiGraphicsExtractor g, double vmx, double vmy, float partialTick);

	default boolean click(ReplayXUi ui, double vmx, double vmy, int button) { return false; }

	default boolean drag(ReplayXUi ui, double vmx, double vmy, int button) { return false; }

	default void release(ReplayXUi ui, double vmx, double vmy, int button) {}

	default boolean scroll(ReplayXUi ui, double vmx, double vmy, double delta) { return false; }

	default boolean key(ReplayXUi ui, KeyEvent event) { return false; }

	default boolean charTyped(ReplayXUi ui, CharacterEvent event) { return false; }

	default void tick() {}
}
