package com.replayx;

import com.replayx.config.ModConfig;
import com.replayx.gui.ReplayXScreen;
import com.replayx.gui.ReplayHudOverlay;
import com.replayx.recording.RecordingManager;
import com.replayx.replay.ReplayManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ReplayXClient implements ClientModInitializer {
	public static final String MOD_ID = "replayx";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static final KeyMapping.Category KEY_CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

	public static KeyMapping OPEN_MENU_KEY;
	private static boolean wasSpaceDown = false;

	@Override
	public void onInitializeClient() {
		ModConfig.get();

		// Register configurable default keybind F (remappable in Minecraft Controls)
		OPEN_MENU_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.replayx.open_menu",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_F,
				KEY_CATEGORY
		));

		// Subtle HUD indicator only while recording or replaying
		HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath(MOD_ID, "status_overlay"),
				ReplayHudOverlay::render
		);

		// Main client tick hook
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (OPEN_MENU_KEY.consumeClick()) {
				toggleMenu(mc);
			}
			// Deterministic MP4 render loop takes exclusive control of tick progression
			com.replayx.render.VideoRenderManager.get().onClientTick(mc);
			// Allow Space key (edge-triggered) to pause/resume while actively replaying
			if (ReplayManager.get().isReplaying()
					&& !com.replayx.render.VideoRenderManager.get().isRendering()) {
				if (mc.gui.screen() == null) {
					boolean spaceDown = InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_SPACE);
					if (spaceDown && !wasSpaceDown) {
						ReplayManager.get().togglePause();
					}
					wasSpaceDown = spaceDown;
				} else {
					wasSpaceDown = false;
				}
				ReplayManager.get().onClientTick(mc);
			} else {
				wasSpaceDown = false;
				if (RecordingManager.get().isRecording()
						&& !com.replayx.render.VideoRenderManager.get().isRendering()) {
					RecordingManager.get().onClientTick(mc);
				}
			}
		});

		// Real-time chunk capture hook (multiplayer & singleplayer)
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			if (RecordingManager.get().isRecording()) {
				RecordingManager.get().onChunkLoad(level, chunk);
			}
		});

		// Auto Record + Replay host world join hooks
		ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
			mc.execute(() -> {
				if (ReplayManager.get().isWaitingForHostWorld()) {
					ReplayManager.get().onPlayJoin(mc);
					return;
				}
				ModConfig cfg = ModConfig.get();
				if (cfg.enabled && cfg.autoRecord && !RecordingManager.get().isRecording() && !ReplayManager.get().isReplaying()) {
					RecordingManager.get().startRecording();
				}
			});
		});

		// Safe shutdown/flush on world disconnect
		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
			RecordingManager.get().shutdownSafe();
			ReplayManager.get().onPlayDisconnect();
		});

		// Safe shutdown hook in case JVM exits abruptly
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				RecordingManager.get().shutdownSafe();
			} catch (Throwable ignored) {
			}
		}, "ReplayX-Shutdown"));

		LOGGER.info("ReplayX initialized for Minecraft 26.2 (Fabric)");
	}

	private static void toggleMenu(Minecraft mc) {
		if (mc.gui.screen() instanceof ReplayXScreen) {
			mc.gui.setScreen(null);
		} else {
			mc.gui.setScreen(ReplayXScreen.open(mc.gui.screen()));
		}
	}
}
