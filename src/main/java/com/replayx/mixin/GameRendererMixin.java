package com.replayx.mixin;

import com.replayx.render.VideoRenderManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks the end of GameRenderer.renderLevel with priority 900 (lower than Iris's 1000),
 * guaranteeing our capture runs AFTER Iris Shaders' color-space composite pass but
 * BEFORE the HUD/GUI is drawn on top. Captures real shadows, reflections, water, AO,
 * PBR resource pack lighting, and shader post-processing from the live Blaze3D pipeline.
 */
@Mixin(value = GameRenderer.class, priority = 900)
public abstract class GameRendererMixin {
	@Inject(method = "renderLevel", at = @At("TAIL"))
	private void replayx$captureRenderedWorldFrame(DeltaTracker deltaTracker, CallbackInfo ci) {
		VideoRenderManager renderer = VideoRenderManager.get();
		if (renderer.isRendering()) {
			renderer.onWorldRenderComplete((GameRenderer) (Object) this);
		}
	}
}
