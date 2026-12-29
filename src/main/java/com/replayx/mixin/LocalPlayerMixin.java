package com.replayx.mixin;

import com.replayx.replay.ReplayManager;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * During replay playback in player perspective, locks the player to the recorded trajectory
 * (no movement drift or gravity falling). Free Fly mode intentionally allows full movement.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
	@Inject(method = "aiStep", at = @At("HEAD"), cancellable = true)
	private void replayx$lockPerspectiveDuringReplay(CallbackInfo ci) {
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && !replay.isFreeFlyEditor()) {
			LocalPlayer self = (LocalPlayer) (Object) this;
			self.setDeltaMovement(0.0, 0.0, 0.0);
			ci.cancel();
		}
	}
}
