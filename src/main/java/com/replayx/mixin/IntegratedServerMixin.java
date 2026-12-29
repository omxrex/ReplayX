package com.replayx.mixin;

import com.replayx.recording.RecordingManager;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps the local integrated server view distance decoupled from the client's low gameplay render distance:
 * - While recording in singleplayer, steps server view distance outward gradually up to Recording Distance
 *   so distant chunks can be captured to disk while gameplay rendering stays low (e.g. 2 chunks).
 * - While replaying, keeps the local replay host view distance matched to the selected Replay Render Distance
 *   (up to 32 chunks) so reconstructed chunks stream through the real ClientLevel + Iris shaders pipeline.
 */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {
	@Redirect(
			method = "tickServer",
			at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I", ordinal = 0)
	)
	private int replayx$overrideServerViewDistance(int a, int b) {
		int base = Math.max(a, b);
		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying()) {
			return Math.max(2, Math.min(32, replay.getReplayRenderDistance()));
		}
		RecordingManager rec = RecordingManager.get();
		if (rec.isRecording()) {
			return Math.max(base, Math.min(32, rec.getSingleplayerTargetViewDistance()));
		}
		return base;
	}
}
