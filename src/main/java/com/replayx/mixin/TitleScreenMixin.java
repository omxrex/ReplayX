package com.replayx.mixin;

import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.UiDrawHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds a clean, small 20x20 ReplayMod-style button right beside Multiplayer on the Minecraft Main Menu.
 * Opens the ReplayX hub directly without entering Singleplayer or Multiplayer.
 * Does not move or modify any existing vanilla menu buttons.
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
	@Unique
	private static final Identifier REPLAYX_MENU_ICON = UiDrawHelper.tex("icon_play_purple");

	protected TitleScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "createNormalMenuOptions", at = @At("TAIL"))
	private void replayx$addReplayButton(int y, int rowHeight, CallbackInfo ci) {
		// In TitleScreen.createNormalMenuOptions, vanilla reassigns its local `y` after
		// each of the 3 buttons (Singleplayer, Multiplayer, Online/Realms), so at TAIL
		// `y` equals y0 + 3*rowHeight. Multiplayer therefore sits at y - 2*rowHeight.
		// Place our small 20x20 button cleanly to the right of Multiplayer (which ends at width/2 + 100).
		int btnX = this.width / 2 + 104;
		int btnY = y - 2 * rowHeight;

		Button replayBtn = new Button(
				btnX, btnY, 20, 20,
				Component.empty(),
				btn -> Minecraft.getInstance().gui.setScreen(ReplayXScreen.open(this)),
				btn -> Component.literal("ReplayX - Replays & Render")
		) {
			@Override
			protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
				this.extractDefaultSprite(g);
				// Render our crisp purple replay triangle centered inside the vanilla button
				UiDrawHelper.drawIcon(g, REPLAYX_MENU_ICON, this.getX() + 3, this.getY() + 3, 14, 128);
			}
		};
		replayBtn.setTooltip(Tooltip.create(Component.literal("ReplayX - Replays & Render")));
		this.addRenderableWidget(replayBtn);
	}
}
