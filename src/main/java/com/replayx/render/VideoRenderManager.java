package com.replayx.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.replayx.compat.IrisBridge;
import com.replayx.recording.ReplayStorage;
import com.replayx.replay.CameraPath;
import com.replayx.replay.ReplayManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Deterministic fixed-timestep MP4 video renderer built on Minecraft 26.2's real Blaze3D pipeline.
 *
 * - Resizes the actual GameRenderer / LevelRenderer framebuffer to the chosen output resolution
 *   so Minecraft and Iris Shaders render natively at 720p/1080p/1440p/custom — not an upscale.
 * - Captures AFTER Iris Shaders finishes shadows, reflections, water, AO and color-space compositing
 *   at GameRenderer.renderLevel TAIL (lower mixin priority than Iris), and BEFORE the HUD/GUI.
 * - Streams captured RGB24 frames to FFmpeg (libx264) or bundled pure-Java JCodec H.264 MP4.
 * - Bounded frame queue and configurable low-memory mode prevent OOM on low-end devices.
 */
public final class VideoRenderManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final VideoRenderManager INSTANCE = new VideoRenderManager();

	public enum State {
		IDLE,
		WAITING_FOR_WORLD,
		WARMING_CHUNKS,
		RENDERING,
		PAUSED,
		FINALIZING,
		DONE,
		CANCELLED,
		ERROR
	}

	private volatile State state = State.IDLE;
	private volatile String statusText = "Idle";
	private volatile String encoderName = "";
	private volatile String activeShaderAtRender = "Vanilla";
	private volatile boolean shaderPipelineActive = false;
	private volatile Path outputFile = null;
	private volatile String lastError = "";

	private ReplayStorage.ReplayEntry targetEntry = null;
	private VideoRenderSettings settings = new VideoRenderSettings();
	private CameraPath cameraPath = new CameraPath();

	private int totalFrames = 0;
	private final AtomicInteger capturedFrames = new AtomicInteger(0);
	private final AtomicInteger encodedFrames = new AtomicInteger(0);
	private volatile boolean captureInFlight = false;
	private long renderStartMs = 0L;
	private long pausedTotalMs = 0L;
	private long pauseStartedMs = 0L;
	private long warmupTicks = 0L;
	private Integer savedFov = null;
	private int savedTargetWidth = -1;
	private int savedTargetHeight = -1;
	private boolean targetResized = false;

	private volatile CameraPath.Pose currentRenderCameraPose = null;
	private int preparedFrameIdx = -1;

	private ArrayBlockingQueue<RawFrame> encodeQueue = new ArrayBlockingQueue<>(8);
	private final AtomicBoolean encoderRunning = new AtomicBoolean(false);
	private Thread encoderThread = null;
	private VideoEncoder activeEncoder = null;

	private static final class RawFrame {
		final byte[] rgb24;
		final int width;
		final int height;

		RawFrame(byte[] rgb24, int width, int height) {
			this.rgb24 = rgb24;
			this.width = width;
			this.height = height;
		}
	}

	private VideoRenderManager() {
	}

	public static VideoRenderManager get() {
		return INSTANCE;
	}

	public State getState() { return state; }
	public boolean isRendering() {
		return state == State.RENDERING || state == State.PAUSED
				|| state == State.WARMING_CHUNKS || state == State.WAITING_FOR_WORLD;
	}
	public boolean isActivelyCapturing() { return state == State.RENDERING; }
	public boolean isPaused() { return state == State.PAUSED; }
	public String getStatusText() { return statusText; }
	public String getEncoderName() { return encoderName; }
	public String getActiveShaderAtRender() { return activeShaderAtRender; }
	public boolean isShaderPipelineActive() { return shaderPipelineActive; }
	public Path getOutputFile() { return outputFile; }
	public String getLastError() { return lastError; }
	public int getTotalFrames() { return totalFrames; }
	public int getEncodedFrames() { return encodedFrames.get(); }
	public int getCapturedFrames() { return capturedFrames.get(); }
	public CameraPath.Pose getCurrentRenderCameraPose() { return currentRenderCameraPose; }

	public float getProgress() {
		if (totalFrames <= 0) return 0.0f;
		return Math.min(1.0f, encodedFrames.get() / (float) totalFrames);
	}

	public String getEtaFormatted() {
		if (state != State.RENDERING && state != State.PAUSED) return "--:--";
		int done = encodedFrames.get();
		if (done < 2 || renderStartMs <= 0L) return "Calculating...";
		long paused = pausedTotalMs + (state == State.PAUSED ? Math.max(0L, System.currentTimeMillis() - pauseStartedMs) : 0L);
		long elapsedMs = Math.max(1L, System.currentTimeMillis() - renderStartMs - paused);
		double msPerFrame = elapsedMs / (double) done;
		int remaining = Math.max(0, totalFrames - done);
		long etaSec = Math.round((remaining * msPerFrame) / 1000.0);
		return String.format("%d:%02d", etaSec / 60, etaSec % 60);
	}

	public boolean startRender(ReplayStorage.ReplayEntry entry, VideoRenderSettings cfg, CameraPath path) {
		Minecraft mc = Minecraft.getInstance();
		if (entry == null || mc == null || isRendering()) return false;

		this.targetEntry = entry;
		this.settings = cfg;
		this.cameraPath = path != null ? path : new CameraPath();
		this.lastError = "";
		this.capturedFrames.set(0);
		this.encodedFrames.set(0);
		this.captureInFlight = false;
		this.preparedFrameIdx = -1;
		this.warmupTicks = 0L;
		this.pausedTotalMs = 0L;
		this.pauseStartedMs = 0L;
		this.shaderPipelineActive = IrisBridge.isShaderPackInUse();
		this.activeShaderAtRender = this.shaderPipelineActive
				? IrisBridge.getCurrentPackName()
				: (IrisBridge.isIrisLoaded() ? "Disabled (Vanilla)" : "Vanilla (No Iris)");

		if (cfg.requireShaders && !this.shaderPipelineActive) {
			this.state = State.ERROR;
			this.lastError = "Require Shaders is enabled but no Iris shader pack is active. "
					+ "Select a pack in Rendering Studio or Settings first.";
			this.statusText = "Error: no shader pack active";
			return false;
		}

		int outW = cfg.effectiveWidth();
		int outH = cfg.effectiveHeight();
		this.encodeQueue = new ArrayBlockingQueue<>(cfg.lowMemoryMode ? 3 : 8);
		this.encodeQueue.clear();

		Path outDir = VideoRenderSettings.resolveOutputDirectory(mc.gameDirectory.toPath(), cfg.outputDirectory);
		String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
		String safeName = (entry.metadata.name != null ? entry.metadata.name : entry.metadata.id)
				.replaceAll("[^a-zA-Z0-9_-]", "_");
		if (safeName.length() > 24) safeName = safeName.substring(0, 24);
		this.outputFile = outDir.resolve(safeName + "_" + outW + "x" + outH + "_" + cfg.fps + "fps_" + stamp + ".mp4");

		this.savedFov = mc.options.fov().get();
		double speed = cfg.videoSpeed > 0.0 ? cfg.videoSpeed : 1.0;
		int replayTicks = Math.max(20, entry.metadata.durationTicks);
		this.totalFrames = Math.max(1, (int) Math.round((replayTicks / 20.0 / speed) * cfg.fps));

		try {
			this.activeEncoder = VideoEncoder.create(this.outputFile, cfg);
			this.encoderName = this.activeEncoder.getName();
		} catch (IOException e) {
			LOGGER.error("Failed to create video encoder", e);
			this.state = State.ERROR;
			this.lastError = e.getMessage() != null ? e.getMessage() : "Encoder init failed";
			this.statusText = "Error: " + this.lastError;
			return false;
		}

		ReplayManager replay = ReplayManager.get();
		if (replay.isReplaying() && replay.getSelectedEntry() != null
				&& replay.getSelectedEntry().directory.equals(entry.directory)) {
			replay.setReplayRenderDistance(cfg.effectiveRenderDistance());
			replay.setPaused(true);
			this.state = State.WARMING_CHUNKS;
			this.statusText = "Preparing chunks & shaders...";
		} else {
			this.state = State.WAITING_FOR_WORLD;
			this.statusText = "Loading replay world...";
			if (!replay.startReplay(entry, cfg.effectiveRenderDistance())) {
				closeEncoderQuietly();
				this.state = State.ERROR;
				this.lastError = "Failed to open replay host world";
				this.statusText = "Error: " + this.lastError;
				return false;
			}
		}

		startEncoderThread();
		LOGGER.info("ReplayX MP4 render -> {} ({}x{} @ {}fps, quality={}, chunks={}, lowMem={}, encoder={}, shader={})",
				outputFile, outW, outH, cfg.fps, cfg.quality.label, cfg.effectiveRenderDistance(),
				cfg.lowMemoryMode, encoderName, activeShaderAtRender);
		return true;
	}

	public void togglePause() {
		if (state == State.RENDERING) {
			state = State.PAUSED;
			pauseStartedMs = System.currentTimeMillis();
			statusText = "Paused";
		} else if (state == State.PAUSED) {
			pausedTotalMs += Math.max(0L, System.currentTimeMillis() - pauseStartedMs);
			state = State.RENDERING;
			statusText = "Rendering...";
		}
	}

	public void cancelRender() {
		if (!isRendering() && state != State.FINALIZING) return;
		this.state = State.CANCELLED;
		this.statusText = "Cancelling...";
		this.currentRenderCameraPose = null;
		stopEncoderAndRestore(true);
		this.statusText = "Cancelled";
	}

	public void onClientTick(Minecraft mc) {
		if (state == State.IDLE || state == State.DONE || state == State.CANCELLED || state == State.ERROR) return;

		ReplayManager replay = ReplayManager.get();
		if (state == State.WAITING_FOR_WORLD) {
			if (replay.isReplaying()) {
				replay.setPaused(true);
				this.warmupTicks = 0L;
				this.state = State.WARMING_CHUNKS;
				this.statusText = "Reconstructing chunks & shaders...";
			}
			return;
		}

		if (state == State.WARMING_CHUNKS) {
			warmupTicks++;
			int target = Math.min(20, Math.max(4, replay.getIndexedChunksCount()));
			int loaded = replay.getAppliedChunksCount();
			if (loaded >= target || warmupTicks >= 120L) {
				// Now that the replay world is live, confirm the real Iris pipeline is active
				this.shaderPipelineActive = IrisBridge.hasActiveShaderPipeline();
				this.activeShaderAtRender = this.shaderPipelineActive
						? IrisBridge.getCurrentPackName()
						: (IrisBridge.isIrisLoaded() ? "Disabled (Vanilla)" : "Vanilla (No Iris)");
				if (settings.requireShaders && !this.shaderPipelineActive) {
					cancelRender();
					this.state = State.ERROR;
					this.lastError = "Iris shader pipeline did not activate for the replay world. "
							+ "Check the shader pack in Rendering Studio or disable Require Shaders.";
					this.statusText = "Error: " + this.lastError;
					return;
				}
				int w = settings.effectiveWidth();
				int h = settings.effectiveHeight();
				applyRenderResolution(mc.gameRenderer, w, h);
				mc.gui.setScreen(null);
				this.renderStartMs = System.currentTimeMillis();
				this.pausedTotalMs = 0L;
				this.pauseStartedMs = 0L;
				this.state = State.RENDERING;
				this.statusText = "Rendering...";
				prepareFramePose(mc, replay, 0);
			} else {
				this.statusText = "Loading chunks (" + loaded + "/" + replay.getIndexedChunksCount() + ")...";
			}
			return;
		}

		if (state == State.RENDERING) {
			int frameIdx = capturedFrames.get();
			if (frameIdx < totalFrames) {
				prepareFramePose(mc, replay, frameIdx);
			}
		}
	}

	private void applyRenderResolution(GameRenderer renderer, int width, int height) {
		if (renderer == null) return;
		if (savedTargetWidth < 0) {
			savedTargetWidth = renderer.mainRenderTarget().width;
			savedTargetHeight = renderer.mainRenderTarget().height;
		}
		try {
			renderer.resize(width, height);
			targetResized = true;
			LOGGER.info("Render target resized to {}x{} (original {}x{})", width, height, savedTargetWidth, savedTargetHeight);
		} catch (Throwable t) {
			LOGGER.error("Failed to resize render target; falling back to current size", t);
			targetResized = false;
		}
	}

	private void restoreRenderResolution() {
		if (!targetResized || savedTargetWidth <= 0) return;
		targetResized = false;
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.gameRenderer != null) {
			try {
				mc.gameRenderer.resize(savedTargetWidth, savedTargetHeight);
			} catch (Throwable t) {
				LOGGER.warn("Failed to restore render target size", t);
			}
		}
		savedTargetWidth = -1;
		savedTargetHeight = -1;
	}

	private void prepareFramePose(Minecraft mc, ReplayManager replay, int frameIdx) {
		if (preparedFrameIdx == frameIdx) return;
		preparedFrameIdx = frameIdx;
		double speed = settings.videoSpeed > 0.0 ? settings.videoSpeed : 1.0;
		double exactTick = frameIdx * (20.0 / Math.max(1, settings.fps)) * speed;
		replay.seekAndApplyTick(mc, exactTick);

		if (settings.useCinematicCamera && cameraPath.hasPath()) {
			CameraPath.Pose pose = cameraPath.evaluate(exactTick);
			this.currentRenderCameraPose = pose;
			if (pose != null && mc.options != null) {
				int roundedFov = Math.max(30, Math.min(110, Math.round(pose.fov)));
				if (mc.options.fov().get() != roundedFov) {
					mc.options.fov().set(roundedFov);
				}
			}
		} else {
			this.currentRenderCameraPose = null;
		}
	}

	/** Called at GameRenderer.renderLevel TAIL after Iris Shaders composite, before HUD/GUI. */
	public void onWorldRenderComplete(GameRenderer gameRenderer) {
		if (state != State.RENDERING) return;
		if (captureInFlight) return;
		if (encodeQueue.remainingCapacity() <= 0) return;

		int frameIdx = capturedFrames.get();
		if (frameIdx >= totalFrames) {
			finishRender();
			return;
		}

		captureInFlight = true;
		try {
			Screenshot.takeScreenshot(gameRenderer.mainRenderTarget(), image -> {
				try {
					if (state != State.RENDERING) {
						image.close();
						return;
					}
					int w = image.getWidth();
					int h = image.getHeight();
					byte[] rgb24 = extractRgb24(image, w, h);
					image.close();

					if (encodeQueue.offer(new RawFrame(rgb24, w, h))) {
						int next = capturedFrames.incrementAndGet();
						if (next >= totalFrames) {
							finishRender();
						} else {
							Minecraft mc = Minecraft.getInstance();
							prepareFramePose(mc, ReplayManager.get(), next);
						}
					}
				} catch (Throwable t) {
					LOGGER.error("Frame capture failed", t);
					lastError = t.getMessage() != null ? t.getMessage() : "Frame capture error";
					state = State.ERROR;
					statusText = "Error: " + lastError;
					stopEncoderAndRestore(true);
				} finally {
					captureInFlight = false;
				}
			});
		} catch (Throwable t) {
			captureInFlight = false;
			LOGGER.error("Frame capture initiation failed", t);
			lastError = t.getMessage() != null ? t.getMessage() : "Frame capture error";
			state = State.ERROR;
			statusText = "Error: " + lastError;
			stopEncoderAndRestore(true);
		}
	}

	private static byte[] extractRgb24(NativeImage image, int w, int h) {
		byte[] rgb = new byte[w * h * 3];
		int idx = 0;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int argb = image.getPixel(x, y);
				rgb[idx++] = (byte) ((argb >>> 16) & 0xFF);
				rgb[idx++] = (byte) ((argb >>> 8) & 0xFF);
				rgb[idx++] = (byte) (argb & 0xFF);
			}
		}
		return rgb;
	}

	private void finishRender() {
		if (state == State.FINALIZING || state == State.DONE) return;
		this.state = State.FINALIZING;
		this.statusText = "Finalizing MP4...";
		this.currentRenderCameraPose = null;
		stopEncoderAndRestore(false);
		if (state == State.FINALIZING) {
			this.state = State.DONE;
			this.statusText = "Render Complete!";
			LOGGER.info("MP4 export complete: {} ({} frames, shader={})", outputFile, encodedFrames.get(), activeShaderAtRender);
		}
	}

	private void startEncoderThread() {
		encoderRunning.set(true);
		encoderThread = new Thread(() -> {
			try {
				while (encoderRunning.get() || !encodeQueue.isEmpty()) {
					RawFrame frame = encodeQueue.poll(40L, TimeUnit.MILLISECONDS);
					if (frame == null) continue;
					VideoEncoder enc = activeEncoder;
					if (enc != null && state != State.CANCELLED && state != State.ERROR) {
						enc.writeFrameRgb(frame.rgb24, frame.width, frame.height);
						encodedFrames.incrementAndGet();
					}
				}
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			} catch (Throwable t) {
				LOGGER.error("Video encoder error", t);
				lastError = t.getMessage() != null ? t.getMessage() : "Encoder write failed";
				state = State.ERROR;
				statusText = "Error: " + lastError;
			} finally {
				closeEncoderQuietly();
			}
		}, "ReplayX-VideoEncoder");
		encoderThread.setDaemon(true);
		encoderThread.setPriority(Thread.NORM_PRIORITY - 1);
		encoderThread.start();
	}

	private void stopEncoderAndRestore(boolean discardQueue) {
		if (discardQueue) encodeQueue.clear();
		encoderRunning.set(false);
		Thread t = encoderThread;
		encoderThread = null;
		if (t != null) {
			try {
				t.join(15000L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		closeEncoderQuietly();
		restoreRenderResolution();

		Minecraft mc = Minecraft.getInstance();
		if (mc != null && savedFov != null && mc.options != null) {
			mc.options.fov().set(savedFov);
			savedFov = null;
		}
	}

	private void closeEncoderQuietly() {
		VideoEncoder enc = activeEncoder;
		activeEncoder = null;
		if (enc != null) {
			try {
				enc.close();
			} catch (IOException e) {
				LOGGER.warn("Error closing encoder", e);
			}
		}
	}

	public void resetStatus() {
		if (state == State.DONE || state == State.CANCELLED || state == State.ERROR) {
			state = State.IDLE;
			statusText = "Idle";
			lastError = "";
		}
	}
}
