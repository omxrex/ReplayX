package com.replayx.mixin;

import com.replayx.render.VideoRenderManager;
import com.replayx.replay.CameraPath;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies smooth cinematic camera path poses (position, yaw, pitch) during both
 * Replay Camera Editor preview and offline shader-enabled MP4 video rendering.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void replayx$applyCinematicPose(float partialTick, CallbackInfo ci) {
		VideoRenderManager renderer = VideoRenderManager.get();
		if (renderer.isRendering()) {
			CameraPath.Pose pose = renderer.getCurrentRenderCameraPose();
			if (pose != null) {
				this.detached = true;
				this.setRotation(pose.yaw, pose.pitch);
				this.setPosition(pose.x, pose.y, pose.z);
			}
			return;
		}
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.isCinematicActive()) {
			CameraPath.Pose pose = replay.getCurrentCinematicPose(partialTick);
			if (pose != null) {
				this.detached = true;
				this.setRotation(pose.yaw, pose.pitch);
				this.setPosition(pose.x, pose.y, pose.z);
			}
		}
	}
}
