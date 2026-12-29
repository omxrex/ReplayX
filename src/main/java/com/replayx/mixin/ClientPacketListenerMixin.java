package com.replayx.mixin;

import com.replayx.recording.RecordingManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleBlockUpdate", at = @At("TAIL"))
	private void replayx$onBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
		RecordingManager manager = RecordingManager.get();
		if (manager.isRecording()) {
			manager.recordBlockChange(packet.getPos(), packet.getBlockState());
		}
	}

	@Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
	private void replayx$onSectionBlocksUpdate(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
		RecordingManager manager = RecordingManager.get();
		if (manager.isRecording()) {
			packet.runUpdates(manager::recordBlockChange);
		}
	}
}
