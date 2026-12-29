package com.replayx.recording;

import com.replayx.config.ModConfig;
import com.replayx.mixin.ClientPacketListenerAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Core ReplayX engine.
 * - Captures real chunk column data up to recordingDistance (2–32 chunks) while gameplay renders low (e.g. 2 chunks).
 * - In multiplayer: strictly respects server view-distance limits; caches every received chunk to disk.
 * - In singleplayer: progressively captures chunks from the integrated ServerLevel chunk cache in a gentle spiral
 *   (bounded per-tick budget & queue depth) so low-end Android devices never stall or run out of RAM.
 * - Records strictly player perspective (position, rotation, pose, held items), block changes, and nearby entities.
 */
public final class RecordingManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final RecordingManager INSTANCE = new RecordingManager();

	private RecordingWriter writer;
	private boolean recording = false;
	private int currentTick = 0;
	private Integer savedGameplayRenderDistance = null;
	private final List<FrameSnapshot.BlockChange> pendingBlockChanges = Collections.synchronizedList(new ArrayList<>());

	// Spiral scan state for gentle singleplayer distant-chunk capture
	private final Set<Long> visitedChunks = new HashSet<>();
	private final List<int[]> spiralOffsets = new ArrayList<>();
	private int spiralIndex = 0;
	private int spiralCenterChunkX = Integer.MIN_VALUE;
	private int spiralCenterChunkZ = Integer.MIN_VALUE;
	private int spiralRadiusBuilt = -1;
	private volatile int singleplayerTargetViewDistance = 2;

	// Live UI stats cache
	private volatile String lastStatusMessage = "";
	private volatile long lastStatusMessageUntilMs = 0L;

	private RecordingManager() {
	}

	public static RecordingManager get() {
		return INSTANCE;
	}

	public boolean isRecording() {
		return recording && writer != null;
	}

	public int getSingleplayerTargetViewDistance() {
		return singleplayerTargetViewDistance;
	}

	public int getRecordedChunksCount() {
		return writer != null ? writer.getRecordedChunksCount() : 0;
	}

	public int getMaxCapturedRadius() {
		return writer != null ? writer.getMaxCapturedRadius() : 0;
	}

	public int getServerViewDistanceLimit() {
		Minecraft mc = Minecraft.getInstance();
		if (writer != null && writer.getServerViewLimit() > 0) {
			return writer.getServerViewLimit();
		}
		if (mc.hasSingleplayerServer()) {
			return ModConfig.get().recordingDistance;
		}
		ClientPacketListener conn = mc.getConnection();
		if (conn instanceof ClientPacketListenerAccessor acc) {
			return Math.max(0, acc.replayx$getServerChunkRadius());
		}
		return 0;
	}

	public long getStorageUsedBytes() {
		return writer != null ? writer.getTotalBytes() : 0L;
	}

	public int getDurationTicks() {
		return writer != null ? writer.getDurationTicks() : 0;
	}

	public int getPendingChunks() {
		return writer != null ? writer.getPendingChunks() : 0;
	}

	public String getActiveMessage() {
		if (System.currentTimeMillis() < lastStatusMessageUntilMs) {
			return lastStatusMessage;
		}
		return "";
	}

	public void showMessage(String msg, long durationMs) {
		this.lastStatusMessage = msg;
		this.lastStatusMessageUntilMs = System.currentTimeMillis() + durationMs;
	}

	public void applyGameplayRenderDistanceNow() {
		if (!isRecording()) return;
		Minecraft mc = Minecraft.getInstance();
		int target = ModConfig.get().gameplayRenderDistance;
		if (mc.options.renderDistance().get() != target) {
			mc.options.renderDistance().set(target);
		}
	}

	public void startRecording() {
		Minecraft mc = Minecraft.getInstance();
		ModConfig cfg = ModConfig.get();
		if (!cfg.enabled) {
			showMessage("Enable ReplayX first!", 2500L);
			return;
		}
		if (isRecording()) {
			return;
		}
		if (mc.level == null || mc.player == null) {
			showMessage("Join a world to start recording!", 2500L);
			return;
		}
		if (com.replayx.replay.ReplayManager.get().isReplaying()) {
			showMessage("Exit replay before recording!", 2500L);
			return;
		}

		// Save current render distance and switch gameplay rendering to the configured low distance
		if (savedGameplayRenderDistance == null) {
			savedGameplayRenderDistance = mc.options.renderDistance().get();
		}
		mc.options.renderDistance().set(cfg.gameplayRenderDistance);

		String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
		String worldTag = resolveWorldName(mc);
		String safeTag = worldTag.replaceAll("[^a-zA-Z0-9_-]", "_");
		if (safeTag.length() > 24) safeTag = safeTag.substring(0, 24);
		String id = stamp + "_" + (safeTag.isEmpty() ? "world" : safeTag);

		Path gameDir = mc.gameDirectory.toPath();
		Path replayDir = ReplayStorage.getRecordingsRoot(gameDir).resolve(id);

		ReplayMetadata meta = new ReplayMetadata();
		meta.id = id;
		meta.name = worldTag;
		meta.dimension = mc.level.dimension().identifier().toString();
		meta.createdAtMs = System.currentTimeMillis();
		meta.recordingDistance = cfg.recordingDistance;
		meta.gameplayRenderDistance = cfg.gameplayRenderDistance;
		meta.minY = mc.level.getMinY();
		meta.height = mc.level.getHeight();
		meta.startX = mc.player.getX();
		meta.startY = mc.player.getY();
		meta.startZ = mc.player.getZ();
		meta.startYaw = mc.player.getYRot();
		meta.startPitch = mc.player.getXRot();
		meta.singleplayer = mc.hasSingleplayerServer();

		int serverLimit = detectServerViewLimit(mc, cfg.recordingDistance);
		meta.serverViewDistanceLimit = serverLimit;

		this.visitedChunks.clear();
		this.pendingBlockChanges.clear();
		this.currentTick = 0;
		this.spiralIndex = 0;
		this.spiralCenterChunkX = mc.player.chunkPosition().x();
		this.spiralCenterChunkZ = mc.player.chunkPosition().z();
		rebuildSpiral(cfg.recordingDistance);
		this.singleplayerTargetViewDistance = Math.min(cfg.recordingDistance, Math.max(cfg.gameplayRenderDistance + 2, 6));

		RecordingWriter w = new RecordingWriter(replayDir, meta, cfg.maxQueuedChunks);
		try {
			w.start();
		} catch (IOException e) {
			LOGGER.error("Failed to start ReplayX", e);
			showMessage("Storage error - check free space!", 3000L);
			restoreRenderDistance(mc);
			return;
		}
		w.updateServerViewLimit(serverLimit);

		this.writer = w;
		this.recording = true;

		// Capture already-loaded client chunks immediately (bounded gently)
		captureCurrentlyLoadedClientChunks(mc);
		showMessage("Recording started", 2000L);
		LOGGER.info("ReplayX started: {} (rec={} chunks, gameplay={} chunks, serverLimit={})",
				id, cfg.recordingDistance, cfg.gameplayRenderDistance, serverLimit);
	}

	public void stopRecording() {
		if (!recording && writer == null) return;
		this.recording = false;
		RecordingWriter toClose = this.writer;
		this.writer = null;
		this.pendingBlockChanges.clear();
		this.visitedChunks.clear();

		Minecraft mc = Minecraft.getInstance();
		restoreRenderDistance(mc);

		if (toClose != null) {
			toClose.close();
			LOGGER.info("ReplayX stopped: {} ({} chunks, radius {}, {} bytes)",
					toClose.getMetadata().id,
					toClose.getRecordedChunksCount(),
					toClose.getMaxCapturedRadius(),
					toClose.getTotalBytes());
		}
		showMessage("Recording saved!", 2000L);
	}

	public void shutdownSafe() {
		if (recording || writer != null) {
			stopRecording();
		}
	}

	public void onChunkLoad(ClientLevel level, LevelChunk chunk) {
		if (!isRecording() || writer == null) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		int maxDist = ModConfig.get().recordingDistance;
		int pcx = mc.player.chunkPosition().x();
		int pcz = mc.player.chunkPosition().z();
		int cx = chunk.getPos().x();
		int cz = chunk.getPos().z();
		if (Math.max(Math.abs(cx - pcx), Math.abs(cz - pcz)) > maxDist) return;

		long key = ChunkSnapshot.key(cx, cz);
		if (visitedChunks.contains(key)) return;
		if (writer.getPendingChunks() >= ModConfig.get().maxQueuedChunks - 4) return;

		visitedChunks.add(key);
		ChunkSnapshot snap = ChunkSnapshotExtractor.extract(chunk, level.getLightEngine());
		writer.enqueueChunk(snap, pcx, pcz);
	}

	public void recordBlockChange(BlockPos pos, BlockState state) {
		if (!isRecording() || pos == null || state == null) return;
		if (pendingBlockChanges.size() >= 512) return; // bounded per tick for low-end devices
		pendingBlockChanges.add(new FrameSnapshot.BlockChange(
				pos.getX(), pos.getY(), pos.getZ(), BlockStateParser.serialize(state)
		));
	}

	public void onClientTick(Minecraft mc) {
		if (!isRecording() || writer == null) return;
		if (mc.level == null || mc.player == null) {
			stopRecording();
			return;
		}
		if (mc.isPaused()) return;

		ModConfig cfg = ModConfig.get();
		if (!cfg.enabled) {
			stopRecording();
			return;
		}

		// Keep server view-distance limit updated honestly
		writer.updateServerViewLimit(detectServerViewLimit(mc, cfg.recordingDistance));

		LocalPlayer player = mc.player;
		int pcx = player.chunkPosition().x();
		int pcz = player.chunkPosition().z();

		// Rebuild spiral if player moved significantly or recordingDistance changed
		if (spiralRadiusBuilt != cfg.recordingDistance ||
				Math.abs(pcx - spiralCenterChunkX) > 2 ||
				Math.abs(pcz - spiralCenterChunkZ) > 2) {
			spiralCenterChunkX = pcx;
			spiralCenterChunkZ = pcz;
			spiralIndex = 0;
			rebuildSpiral(cfg.recordingDistance);
		}

		// Singleplayer gentle background capture of distant chunks up to recordingDistance
		if (mc.hasSingleplayerServer()) {
			tickSingleplayerChunkCapture(mc, pcx, pcz, cfg);
		}

		// Drain block changes safely
		List<FrameSnapshot.BlockChange> blockChanges;
		synchronized (pendingBlockChanges) {
			if (pendingBlockChanges.isEmpty()) {
				blockChanges = Collections.emptyList();
			} else {
				blockChanges = new ArrayList<>(pendingBlockChanges);
				pendingBlockChanges.clear();
			}
		}

		// Capture nearby visible entities (bounded count for PojavLauncher)
		List<FrameSnapshot.EntitySnapshot> entities = captureEntities(mc.level, player, cfg.maxTrackedEntities);

		byte flags = 0;
		if (player.onGround()) flags |= 1;
		if (player.isShiftKeyDown()) flags |= 2;
		if (player.isSprinting()) flags |= 4;
		if (player.isSwimming()) flags |= 8;

		FrameSnapshot frame = new FrameSnapshot(
				currentTick++,
				player.getX(),
				player.getY(),
				player.getZ(),
				player.getYRot(),
				player.getXRot(),
				player.getYHeadRot(),
				flags,
				itemId(player.getMainHandItem()),
				itemId(player.getOffhandItem()),
				blockChanges,
				entities
		);
		writer.enqueueFrame(frame);
	}

	private void tickSingleplayerChunkCapture(Minecraft mc, int pcx, int pcz, ModConfig cfg) {
		IntegratedServer server = mc.getSingleplayerServer();
		if (server == null) return;
		if (writer.getPendingChunks() > cfg.maxQueuedChunks / 2) return;

		ServerLevel serverLevel = server.getLevel(mc.level.dimension());
		if (serverLevel == null) return;

		// Expand integrated server chunk radius gradually so low-end phones never freeze
		int targetDist = Math.min(cfg.recordingDistance, Math.max(cfg.gameplayRenderDistance + 2, writer.getMaxCapturedRadius() + 4));
		singleplayerTargetViewDistance = targetDist;

		ServerChunkCache serverChunks = serverLevel.getChunkSource();
		int capturedThisTick = 0;
		int checked = 0;
		int budgetPerTick = 2;
		int maxChecksPerTick = 28;

		while (spiralIndex < spiralOffsets.size() && capturedThisTick < budgetPerTick && checked < maxChecksPerTick) {
			int[] off = spiralOffsets.get(spiralIndex++);
			int cx = spiralCenterChunkX + off[0];
			int cz = spiralCenterChunkZ + off[1];
			long key = ChunkSnapshot.key(cx, cz);
			if (visitedChunks.contains(key)) continue;

			checked++;
			LevelChunk serverChunk = serverChunks.getChunkNow(cx, cz);
			if (serverChunk != null) {
				visitedChunks.add(key);
				ChunkSnapshot snap = ChunkSnapshotExtractor.extract(serverChunk, serverLevel.getLightEngine());
				if (writer.enqueueChunk(snap, pcx, pcz)) {
					capturedThisTick++;
				}
			}
		}

		// Wrap around slowly to catch newly loaded/generated chunks from integrated server
		if (spiralIndex >= spiralOffsets.size()) {
			spiralIndex = 0;
		}
	}

	private void captureCurrentlyLoadedClientChunks(Minecraft mc) {
		if (mc.level == null || mc.player == null || writer == null) return;
		int pcx = mc.player.chunkPosition().x();
		int pcz = mc.player.chunkPosition().z();
		int radius = Math.min(ModConfig.get().recordingDistance, mc.options.renderDistance().get() + 2);
		for (int dz = -radius; dz <= radius; dz++) {
			for (int dx = -radius; dx <= radius; dx++) {
				int cx = pcx + dx;
				int cz = pcz + dz;
				LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
				if (chunk != null) {
					onChunkLoad(mc.level, chunk);
				}
			}
		}
	}

	private List<FrameSnapshot.EntitySnapshot> captureEntities(ClientLevel level, LocalPlayer player, int maxCount) {
		List<FrameSnapshot.EntitySnapshot> list = new ArrayList<>();
		double maxDistSq = 96.0 * 96.0;
		for (Entity ent : level.entitiesForRendering()) {
			if (ent == player || ent.isRemoved()) continue;
			if (ent.distanceToSqr(player) > maxDistSq) continue;
			Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(ent.getType());
			byte flags = 0;
			if (ent.onGround()) flags |= 1;
			if (ent.isShiftKeyDown()) flags |= 2;
			if (ent.isSprinting()) flags |= 4;
			list.add(new FrameSnapshot.EntitySnapshot(
					ent.getId(),
					id != null ? id.toString() : "minecraft:pig",
					ent.getX(),
					ent.getY(),
					ent.getZ(),
					ent.getYRot(),
					ent.getXRot(),
					flags
			));
			if (list.size() >= maxCount) break;
		}
		return list;
	}

	private void rebuildSpiral(int radius) {
		spiralOffsets.clear();
		spiralRadiusBuilt = radius;
		for (int dz = -radius; dz <= radius; dz++) {
			for (int dx = -radius; dx <= radius; dx++) {
				spiralOffsets.add(new int[]{dx, dz});
			}
		}
		spiralOffsets.sort(Comparator.comparingInt(a -> a[0] * a[0] + a[1] * a[1]));
	}

	private int detectServerViewLimit(Minecraft mc, int requested) {
		if (mc.hasSingleplayerServer()) {
			return requested;
		}
		ClientPacketListener conn = mc.getConnection();
		if (conn instanceof ClientPacketListenerAccessor acc) {
			int r = acc.replayx$getServerChunkRadius();
			if (r > 0) return Math.min(requested, r);
		}
		return 0;
	}

	private void restoreRenderDistance(Minecraft mc) {
		if (savedGameplayRenderDistance != null && mc != null && mc.options != null) {
			mc.options.renderDistance().set(savedGameplayRenderDistance);
			savedGameplayRenderDistance = null;
		}
	}

	private static String resolveWorldName(Minecraft mc) {
		if (mc.getSingleplayerServer() != null) {
			return mc.getSingleplayerServer().getWorldData().getLevelName();
		}
		if (mc.getCurrentServer() != null && mc.getCurrentServer().name != null) {
			return mc.getCurrentServer().name;
		}
		return "World";
	}

	private static String itemId(ItemStack stack) {
		if (stack == null || stack.isEmpty()) return "";
		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
		return id != null ? id.toString() : "";
	}
}
