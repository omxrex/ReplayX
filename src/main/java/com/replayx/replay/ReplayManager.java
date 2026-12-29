package com.replayx.replay;

import com.replayx.recording.*;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reconstructs recorded ReplayX worlds directly inside a real Minecraft 26.2 ClientLevel
 * so standard Blaze3D rendering, PBR resource packs, and Iris shaders work seamlessly up to 32 chunks.
 *
 * Supports both:
 *  - Player Perspective playback (exact recorded player view)
 *  - Smooth Cinematic Camera Paths (Catmull-Rom / Linear keyframes, Orbit/Flyby presets, Camera Editor free-fly)
 */
public final class ReplayManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final ReplayManager INSTANCE = new ReplayManager();
	private static final String HOST_WORLD_NAME = ".replayx_replay_host";
	private static final int REPLAY_ENTITY_ID_OFFSET = 900_000;

	private volatile boolean replaying = false;
	private volatile boolean waitingForHostWorld = false;
	private volatile boolean paused = false;
	private volatile double playbackSpeed = 1.0;
	private double tickAccumulator = 0.0;
	private volatile int replayRenderDistance = 16;

	// Camera modes
	private volatile boolean cinematicPreview = false;
	private volatile boolean freeFlyEditor = false;
	private CameraPath cameraPath = new CameraPath();

	private ReplayStorage.ReplayEntry activeEntry = null;
	private Map<Long, ReplayStorage.ChunkIndexEntry> chunkIndex = Collections.emptyMap();
	private List<FrameSnapshot> frames = Collections.emptyList();
	private int currentTick = 0;
	private int lastAppliedBlockTick = -1;
	/** Original block states for every position touched by recorded block deltas (for accurate seeking). */
	private final Map<Long, BlockState> baselineBlockStates = new HashMap<>();
	private Integer savedUserRenderDistance = null;

	// Background disk chunk loader (bounded queue keeps RAM low on PojavLauncher)
	private Thread loaderThread = null;
	private final AtomicBoolean loaderRunning = new AtomicBoolean(false);
	private final ArrayBlockingQueue<Long> loadRequests = new ArrayBlockingQueue<>(512);
	private final ArrayBlockingQueue<ChunkSnapshot> readyChunks = new ArrayBlockingQueue<>(32);
	private final Set<Long> requestedChunks = ConcurrentHashMap.newKeySet();
	private final Set<Long> appliedChunks = new HashSet<>();

	// Block state string cache (bounded)
	private final Map<String, BlockState> blockStateCache = new HashMap<>(256);
	private final Set<Integer> spawnedReplayEntityIds = new HashSet<>();
	private final Map<Integer, Entity> replayEntities = new HashMap<>();

	private ReplayManager() {
	}

	public static ReplayManager get() {
		return INSTANCE;
	}

	public boolean isReplaying() {
		return replaying && activeEntry != null;
	}

	public boolean isWaitingForHostWorld() {
		return waitingForHostWorld;
	}

	public boolean isPaused() {
		return paused;
	}

	public void setPaused(boolean p) {
		this.paused = p;
	}

	public void togglePause() {
		if (isReplaying()) {
			paused = !paused;
			tickAccumulator = 0.0;
		}
	}

	public double getPlaybackSpeed() {
		return playbackSpeed;
	}

	/** Sets interactive replay playback speed (0.25x - 4x), affecting tick advancement only. */
	public void setPlaybackSpeed(double speed) {
		this.playbackSpeed = Math.max(0.25, Math.min(4.0, speed));
	}

	public void seekToTick(double tick) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && isReplaying()) {
			seekAndApplyTick(mc, tick);
		}
	}

	public boolean isCinematicActive() {
		return cinematicPreview && !freeFlyEditor && cameraPath != null && cameraPath.hasPath();
	}

	public boolean isCinematicPreviewEnabled() {
		return cinematicPreview;
	}

	public void setCinematicPreview(boolean enabled) {
		this.cinematicPreview = enabled;
	}

	public boolean isFreeFlyEditor() {
		return freeFlyEditor;
	}

	public void setFreeFlyEditor(boolean enabled) {
		this.freeFlyEditor = enabled;
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.player != null && isReplaying()) {
			mc.player.setNoGravity(true);
			mc.player.getAbilities().flying = enabled;
		}
	}

	public CameraPath getCameraPath() {
		return cameraPath;
	}

	public void saveCameraPath() {
		if (activeEntry != null && cameraPath != null) {
			cameraPath.save(activeEntry.directory);
		}
	}

	public CameraPath.Pose getCurrentCinematicPose(float partialTick) {
		if (cameraPath == null || !cameraPath.hasPath()) return null;
		double t = paused ? currentTick : (currentTick + partialTick);
		return cameraPath.evaluate(t);
	}

	public ReplayStorage.ReplayEntry getSelectedEntry() {
		return activeEntry;
	}

	public int getAppliedChunksCount() {
		return appliedChunks.size();
	}

	public int getIndexedChunksCount() {
		return chunkIndex.size();
	}

	public int getReplayRenderDistance() {
		return replayRenderDistance;
	}

	public void setReplayRenderDistance(int dist) {
		int max = activeEntry != null ? Math.max(2, Math.min(32, activeEntry.metadata.recordingDistance)) : 32;
		this.replayRenderDistance = Math.max(2, Math.min(max, dist));
		Minecraft mc = Minecraft.getInstance();
		if (isReplaying() && mc.options != null) {
			mc.options.renderDistance().set(this.replayRenderDistance);
		}
	}

	public ReplayMetadata getActiveMetadata() {
		return activeEntry != null ? activeEntry.metadata : new ReplayMetadata();
	}

	public int getCurrentTick() {
		return currentTick;
	}

	public void setCurrentTick(int tick) {
		if (frames.isEmpty()) {
			currentTick = 0;
			return;
		}
		currentTick = Math.max(0, Math.min(frames.size() - 1, tick));
	}

	public int getTotalTicks() {
		return frames.isEmpty() ? 0 : frames.size();
	}

	public List<FrameSnapshot> getRecordedFrames() {
		return Collections.unmodifiableList(frames);
	}

	public FrameSnapshot getFrameAtTick(double tick) {
		if (frames.isEmpty()) return null;
		int i = Math.max(0, Math.min(frames.size() - 1, (int) Math.floor(tick)));
		return frames.get(i);
	}

	public boolean startReplay(ReplayStorage.ReplayEntry entry, int requestedDistance) {
		Minecraft mc = Minecraft.getInstance();
		if (entry == null || mc == null) return false;

		stopReplayInternal(false);

		try {
			this.chunkIndex = ReplayStorage.readChunkIndex(entry.directory);
			this.frames = ReplayStorage.loadAllFrames(entry.directory);
			this.cameraPath = CameraPath.load(entry.directory);
		} catch (IOException e) {
			LOGGER.error("Failed to read replay files from {}", entry.directory, e);
			return false;
		}

		this.activeEntry = entry;
		this.replayRenderDistance = Math.max(2, Math.min(32, requestedDistance));
		this.currentTick = 0;
		this.tickAccumulator = 0.0;
		this.lastAppliedBlockTick = -1;
		this.baselineBlockStates.clear();
		this.paused = false;
		this.freeFlyEditor = false;
		this.cinematicPreview = this.cameraPath.hasPath();
		this.appliedChunks.clear();
		this.requestedChunks.clear();
		this.loadRequests.clear();
		this.readyChunks.clear();
		this.blockStateCache.clear();
		this.spawnedReplayEntityIds.clear();
		this.replayEntities.clear();

		if (savedUserRenderDistance == null) {
			savedUserRenderDistance = mc.options.renderDistance().get();
		}
		mc.options.renderDistance().set(this.replayRenderDistance);

		this.waitingForHostWorld = true;
		this.replaying = false;

		if (mc.level != null) {
			mc.disconnectFromWorld(Component.literal("Opening ReplayX Replay..."));
		}

		try {
			LevelStorageSource source = mc.getLevelSource();
			try {
				if (source.levelExists(HOST_WORLD_NAME)) {
					try (LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(HOST_WORLD_NAME)) {
						access.deleteLevel();
					}
				}
			} catch (Exception cleanupErr) {
				LOGGER.warn("Could not clean previous replay host world", cleanupErr);
			}

			LevelSettings settings = new LevelSettings(
					"ReplayX Replay",
					GameType.CREATIVE,
					new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, true),
					false,
					WorldDataConfiguration.DEFAULT
			);
			WorldOptions worldOptions = new WorldOptions(0L, false, false);

			mc.createWorldOpenFlows().createFreshLevel(
					HOST_WORLD_NAME,
					settings,
					worldOptions,
					ReplayManager::createVoidDimensions,
					null
			);
			return true;
		} catch (Exception e) {
			LOGGER.error("Failed to launch local replay host world", e);
			waitingForHostWorld = false;
			restoreRenderDistance(mc);
			return false;
		}
	}

	private static WorldDimensions createVoidDimensions(HolderLookup.Provider registries) {
		HolderLookup.RegistryLookup<DimensionType> dimTypes = registries.lookupOrThrow(Registries.DIMENSION_TYPE);
		HolderLookup.RegistryLookup<Biome> biomes = registries.lookupOrThrow(Registries.BIOME);

		Holder<DimensionType> overworldType = dimTypes.getOrThrow(BuiltinDimensionTypes.OVERWORLD);
		Holder<Biome> plains = biomes.getOrThrow(Biomes.PLAINS);

		FlatLevelGeneratorSettings flatSettings = new FlatLevelGeneratorSettings(
				Optional.empty(),
				plains,
				Collections.emptyList()
		);
		flatSettings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.AIR));
		flatSettings.updateLayers();

		FlatLevelSource voidGenerator = new FlatLevelSource(flatSettings);
		Map<net.minecraft.resources.ResourceKey<LevelStem>, LevelStem> stems = new LinkedHashMap<>();
		stems.put(LevelStem.OVERWORLD, new LevelStem(overworldType, voidGenerator));
		return new WorldDimensions(stems);
	}

	public void onPlayJoin(Minecraft mc) {
		if (!waitingForHostWorld || activeEntry == null) {
			return;
		}
		this.waitingForHostWorld = false;
		this.replaying = true;
		this.currentTick = 0;
		this.lastAppliedBlockTick = -1;
		this.baselineBlockStates.clear();

		mc.options.renderDistance().set(this.replayRenderDistance);
		if (mc.player != null) {
			mc.player.setNoGravity(true);
			ReplayMetadata m = activeEntry.metadata;
			mc.player.snapTo(m.startX, m.startY, m.startZ, m.startYaw, m.startPitch);
			mc.player.setYHeadRot(m.startYaw);
		}

		startLoaderThread(activeEntry.directory);
		queueChunksAround(
				((int) Math.floor(activeEntry.metadata.startX)) >> 4,
				((int) Math.floor(activeEntry.metadata.startZ)) >> 4
		);
		LOGGER.info("ReplayX replay started: {} ({} chunks indexed, {} ticks, distance={})",
				activeEntry.metadata.id, chunkIndex.size(), frames.size(), replayRenderDistance);
	}

	public void onPlayDisconnect() {
		if (waitingForHostWorld) return;
		if (replaying) {
			stopReplayInternal(false);
		}
	}

	public void stopReplay() {
		Minecraft mc = Minecraft.getInstance();
		boolean wasReplaying = replaying || waitingForHostWorld;
		stopReplayInternal(false);
		if (wasReplaying && mc != null && mc.level != null) {
			mc.disconnectFromWorld(Component.literal("Exited ReplayX Replay"));
		}
		if (mc != null) {
			try {
				LevelStorageSource source = mc.getLevelSource();
				if (source.levelExists(HOST_WORLD_NAME)) {
					try (LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(HOST_WORLD_NAME)) {
						access.deleteLevel();
					}
				}
			} catch (Exception e) {
				LOGGER.warn("Failed to clean up replay host world", e);
			}
		}
	}

	private void stopReplayInternal(boolean keepHostFlag) {
		this.replaying = false;
		if (!keepHostFlag) {
			this.waitingForHostWorld = false;
		}
		this.paused = false;
		this.freeFlyEditor = false;
		this.cinematicPreview = false;
		stopLoaderThread();

		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.level != null) {
			clearReplayEntities(mc.level);
		}
		if (mc != null && mc.player != null) {
			mc.player.setNoGravity(false);
		}
		this.spawnedReplayEntityIds.clear();
		this.replayEntities.clear();
		this.appliedChunks.clear();
		this.requestedChunks.clear();
		this.loadRequests.clear();
		this.readyChunks.clear();
		this.blockStateCache.clear();
		this.baselineBlockStates.clear();
		this.lastAppliedBlockTick = -1;
		this.chunkIndex = Collections.emptyMap();
		this.frames = Collections.emptyList();
		this.activeEntry = null;
		restoreRenderDistance(mc);
	}

	public void seekAndApplyTick(Minecraft mc, double exactTick) {
		if (!isReplaying() || mc.level == null || mc.player == null) return;
		if (frames.isEmpty()) {
			ReplayMetadata m = activeEntry.metadata;
			mc.player.snapTo(m.startX, m.startY, m.startZ, m.startYaw, m.startPitch);
			mc.player.setYHeadRot(m.startYaw);
			return;
		}
		int i0 = Math.max(0, Math.min(frames.size() - 1, (int) Math.floor(exactTick)));
		int i1 = Math.max(0, Math.min(frames.size() - 1, i0 + 1));
		float frac = (float) Math.max(0.0, Math.min(1.0, exactTick - i0));
		this.currentTick = i0;

		FrameSnapshot f0 = frames.get(i0);
		FrameSnapshot f1 = frames.get(i1);

		double px = f0.px + (f1.px - f0.px) * frac;
		double py = f0.py + (f1.py - f0.py) * frac;
		double pz = f0.pz + (f1.pz - f0.pz) * frac;
		float yaw = lerpAngle(f0.yaw, f1.yaw, frac);
		float pitch = f0.pitch + (f1.pitch - f0.pitch) * frac;
		float headYaw = lerpAngle(f0.headYaw, f1.headYaw, frac);

		LocalPlayer player = mc.player;
		player.setNoGravity(true);
		player.snapTo(px, py, pz, yaw, pitch);
		player.setYHeadRot(headYaw);
		player.setDeltaMovement(0.0, 0.0, 0.0);

		boolean sneaking = (f0.flags & 2) != 0;
		boolean sprinting = (f0.flags & 4) != 0;
		boolean swimming = (f0.flags & 8) != 0;
		player.setShiftKeyDown(sneaking);
		player.setSprinting(sprinting);
		if (swimming) player.setPose(Pose.SWIMMING);
		else if (sneaking) player.setPose(Pose.CROUCHING);
		else player.setPose(Pose.STANDING);

		player.setItemInHand(InteractionHand.MAIN_HAND, resolveItemStack(f0.mainHandItem));
		player.setItemInHand(InteractionHand.OFF_HAND, resolveItemStack(f0.offHandItem));

		syncBlockChangesTo(mc.level, i0);
		syncReplayEntities(mc.level, f0.entities);
		queueChunksAround(((int) Math.floor(px)) >> 4, ((int) Math.floor(pz)) >> 4);
	}

	/** Applies one recorded block delta, remembering the original chunk state for backward seeking. */
	private void applyBlockChange(ClientLevel level, FrameSnapshot.BlockChange bc) {
		BlockPos bp = new BlockPos(bc.x, bc.y, bc.z);
		baselineBlockStates.putIfAbsent(bp.asLong(), level.getBlockState(bp));
		HolderLookup<Block> blockLookup = level.registryAccess().lookupOrThrow(Registries.BLOCK);
		level.setBlock(bp, parseBlockState(blockLookup, bc.blockState), 2);
	}

	/**
	 * Brings world block deltas exactly to targetTick, including when seeking forward over
	 * multiple ticks or scrubbing backward (reverts to baseline then replays deltas up to targetTick).
	 */
	private void syncBlockChangesTo(ClientLevel level, int targetTick) {
		if (frames.isEmpty()) return;
		int target = Math.max(0, Math.min(frames.size() - 1, targetTick));
		if (target == lastAppliedBlockTick) return;
		if (target < lastAppliedBlockTick || lastAppliedBlockTick < 0) {
			for (Map.Entry<Long, BlockState> entry : baselineBlockStates.entrySet()) {
				level.setBlock(BlockPos.of(entry.getKey()), entry.getValue(), 2);
			}
			baselineBlockStates.clear();
			for (int t = 0; t <= target; t++) {
				List<FrameSnapshot.BlockChange> changes = frames.get(t).blockChanges;
				if (changes != null) {
					for (FrameSnapshot.BlockChange bc : changes) applyBlockChange(level, bc);
				}
			}
		} else {
			for (int t = lastAppliedBlockTick + 1; t <= target; t++) {
				List<FrameSnapshot.BlockChange> changes = frames.get(t).blockChanges;
				if (changes != null) {
					for (FrameSnapshot.BlockChange bc : changes) applyBlockChange(level, bc);
				}
			}
		}
		lastAppliedBlockTick = target;
	}

	public void onClientTick(Minecraft mc) {
		if (!isReplaying() || mc.level == null || mc.player == null) return;

		ClientLevel level = mc.level;
		LocalPlayer player = mc.player;

		// Stream up to 4 recorded chunks per tick during warmup/playback for crisp reconstruction
		applyPendingChunks(level, com.replayx.render.VideoRenderManager.get().isRendering() ? 6 : 3);

		// When offline video renderer is actively driving frames, let it control tick stepping
		if (com.replayx.render.VideoRenderManager.get().isActivelyCapturing()) {
			return;
		}

		// In Camera Editor free-fly mode, allow player to fly freely and frame keyframes!
		if (freeFlyEditor) {
			player.setNoGravity(true);
			player.getAbilities().flying = true;
			if (!frames.isEmpty()) {
				int idx = Math.min(currentTick, frames.size() - 1);
				syncReplayEntities(level, frames.get(idx).entities);
			}
			queueChunksAround(player.chunkPosition().x(), player.chunkPosition().z());
			return;
		}

		player.setNoGravity(true);

		if (!frames.isEmpty()) {
			int idx = Math.min(currentTick, frames.size() - 1);
			FrameSnapshot frame = frames.get(idx);

			if (!isCinematicActive()) {
				player.snapTo(frame.px, frame.py, frame.pz, frame.yaw, frame.pitch);
				player.setYHeadRot(frame.headYaw);
				player.setDeltaMovement(0.0, 0.0, 0.0);
			}

			boolean sneaking = (frame.flags & 2) != 0;
			boolean sprinting = (frame.flags & 4) != 0;
			boolean swimming = (frame.flags & 8) != 0;
			player.setShiftKeyDown(sneaking);
			player.setSprinting(sprinting);
			if (swimming) player.setPose(Pose.SWIMMING);
			else if (sneaking) player.setPose(Pose.CROUCHING);
			else player.setPose(Pose.STANDING);

			player.setItemInHand(InteractionHand.MAIN_HAND, resolveItemStack(frame.mainHandItem));
			player.setItemInHand(InteractionHand.OFF_HAND, resolveItemStack(frame.offHandItem));

			if (!paused) {
				syncBlockChangesTo(level, currentTick);
				syncReplayEntities(level, frame.entities);
				queueChunksAround(((int) Math.floor(frame.px)) >> 4, ((int) Math.floor(frame.pz)) >> 4);

				tickAccumulator += playbackSpeed;
				int steps = (int) tickAccumulator;
				if (steps > 0) {
					tickAccumulator -= steps;
					currentTick = Math.min(frames.size() - 1, currentTick + steps);
					if (currentTick >= frames.size() - 1) {
						paused = true;
						tickAccumulator = 0.0;
					}
				}
			}
		} else {
			ReplayMetadata m = activeEntry.metadata;
			if (!isCinematicActive()) {
				player.snapTo(m.startX, m.startY, m.startZ, m.startYaw, m.startPitch);
				player.setYHeadRot(m.startYaw);
			}
			queueChunksAround(((int) Math.floor(m.startX)) >> 4, ((int) Math.floor(m.startZ)) >> 4);
		}
	}

	private void queueChunksAround(int centerCx, int centerCz) {
		if (chunkIndex.isEmpty() || !loaderRunning.get()) return;
		int r = replayRenderDistance;
		List<Long> missing = new ArrayList<>();
		for (int dz = -r; dz <= r; dz++) {
			for (int dx = -r; dx <= r; dx++) {
				int cx = centerCx + dx;
				int cz = centerCz + dz;
				long key = ChunkSnapshot.key(cx, cz);
				if (chunkIndex.containsKey(key) && !appliedChunks.contains(key) && !requestedChunks.contains(key)) {
					missing.add(key);
				}
			}
		}
		if (missing.isEmpty()) return;
		missing.sort(Comparator.comparingInt(k -> {
			int dx = ChunkSnapshot.keyX(k) - centerCx;
			int dz = ChunkSnapshot.keyZ(k) - centerCz;
			return dx * dx + dz * dz;
		}));
		for (long key : missing) {
			if (loadRequests.offer(key)) {
				requestedChunks.add(key);
			} else {
				break;
			}
		}
	}

	private void applyPendingChunks(ClientLevel level, int budget) {
		HolderLookup<Block> blockLookup = level.registryAccess().lookupOrThrow(Registries.BLOCK);
		LevelLightEngine lightEngine = level.getLightEngine();

		int applied = 0;
		List<ChunkSnapshot> defer = null;

		while (applied < budget) {
			ChunkSnapshot snap = readyChunks.poll();
			if (snap == null) break;

			LevelChunk target = level.getChunkSource().getChunk(snap.chunkX, snap.chunkZ, ChunkStatus.FULL, false);
			if (target == null) {
				if (defer == null) defer = new ArrayList<>();
				defer.add(snap);
				continue;
			}

			applyChunkSnapshot(level, target, lightEngine, blockLookup, snap);
			appliedChunks.add(ChunkSnapshot.key(snap.chunkX, snap.chunkZ));
			applied++;
		}

		if (defer != null) {
			for (ChunkSnapshot snap : defer) {
				readyChunks.offer(snap);
			}
		}
	}

	private void applyChunkSnapshot(ClientLevel level, LevelChunk chunk, LevelLightEngine lightEngine,
									HolderLookup<Block> blockLookup, ChunkSnapshot snap) {
		LevelChunkSection[] sections = chunk.getSections();
		int targetMinSecY = chunk.getMinY() >> 4;

		for (int i = 0; i < snap.sections.length; i++) {
			ChunkSnapshot.SectionSnapshot src = snap.sections[i];
			int secY = snap.minSectionY + i;
			int targetIdx = secY - targetMinSecY;
			if (targetIdx < 0 || targetIdx >= sections.length) continue;

			LevelChunkSection dst = sections[targetIdx];
			if (dst == null) continue;

			if (!src.empty && src.blockIndices != null && !src.palette.isEmpty()) {
				BlockState[] resolved = new BlockState[src.palette.size()];
				for (int p = 0; p < resolved.length; p++) {
					resolved[p] = parseBlockState(blockLookup, src.palette.get(p));
				}
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						int base = (y << 8) | (z << 4);
						for (int x = 0; x < 16; x++) {
							int palIdx = src.blockIndices[base | x];
							BlockState st = (palIdx >= 0 && palIdx < resolved.length) ? resolved[palIdx] : Blocks.AIR.defaultBlockState();
							dst.setBlockState(x, y, z, st, false);
						}
					}
				}
				dst.recalcBlockCounts();
			}

			SectionPos secPos = SectionPos.of(snap.chunkX, secY, snap.chunkZ);
			if (lightEngine != null) {
				if (src.blockLight != null && src.blockLight.length == 2048) {
					lightEngine.queueSectionData(LightLayer.BLOCK, secPos, new DataLayer(src.blockLight.clone()));
				}
				if (src.skyLight != null && src.skyLight.length == 2048) {
					lightEngine.queueSectionData(LightLayer.SKY, secPos, new DataLayer(src.skyLight.clone()));
				}
				lightEngine.updateSectionStatus(secPos, src.empty);
			}

			if (!src.empty) {
				level.setSectionDirtyWithNeighbors(snap.chunkX, secY, snap.chunkZ);
			}
		}
	}

	private void syncReplayEntities(ClientLevel level, List<FrameSnapshot.EntitySnapshot> list) {
		Set<Integer> seen = new HashSet<>();
		if (list != null) {
			for (FrameSnapshot.EntitySnapshot es : list) {
				int mappedId = REPLAY_ENTITY_ID_OFFSET + (es.id & 0xFFFFF);
				seen.add(mappedId);
				Entity ent = replayEntities.get(mappedId);
				if (ent == null || ent.isRemoved()) {
					if ("minecraft:player".equals(es.typeId)) continue;
					Identifier typeKey = Identifier.tryParse(es.typeId);
					if (typeKey == null) continue;
					EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(typeKey);
					if (type == null) continue;
					ent = type.create(level, EntitySpawnReason.COMMAND);
					if (ent == null) continue;
					ent.setId(mappedId);
					ent.setNoGravity(true);
					ent.snapTo(es.x, es.y, es.z, es.yaw, es.pitch);
					ent.setYHeadRot(es.yaw);
					level.addEntity(ent);
					replayEntities.put(mappedId, ent);
					spawnedReplayEntityIds.add(mappedId);
				} else {
					ent.snapTo(es.x, es.y, es.z, es.yaw, es.pitch);
					ent.setYHeadRot(es.yaw);
					ent.setShiftKeyDown((es.flags & 2) != 0);
					ent.setSprinting((es.flags & 4) != 0);
				}
			}
		}
		Iterator<Map.Entry<Integer, Entity>> it = replayEntities.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Integer, Entity> e = it.next();
			if (!seen.contains(e.getKey())) {
				level.removeEntity(e.getKey(), Entity.RemovalReason.DISCARDED);
				spawnedReplayEntityIds.remove(e.getKey());
				it.remove();
			}
		}
	}

	private void clearReplayEntities(ClientLevel level) {
		for (int id : spawnedReplayEntityIds) {
			level.removeEntity(id, Entity.RemovalReason.DISCARDED);
		}
		spawnedReplayEntityIds.clear();
		replayEntities.clear();
	}

	private BlockState parseBlockState(HolderLookup<Block> lookup, String str) {
		if (str == null || str.isEmpty()) return Blocks.AIR.defaultBlockState();
		BlockState cached = blockStateCache.get(str);
		if (cached != null) return cached;
		BlockState result;
		try {
			result = BlockStateParser.parseForBlock(lookup, str, false).blockState();
		} catch (CommandSyntaxException e) {
			result = Blocks.AIR.defaultBlockState();
		}
		if (blockStateCache.size() < 4096) {
			blockStateCache.put(str, result);
		}
		return result;
	}

	private ItemStack resolveItemStack(String itemId) {
		if (itemId == null || itemId.isEmpty()) return ItemStack.EMPTY;
		Identifier id = Identifier.tryParse(itemId);
		if (id == null) return ItemStack.EMPTY;
		Item item = BuiltInRegistries.ITEM.getValue(id);
		if (item == null) return ItemStack.EMPTY;
		return new ItemStack(item);
	}

	private void startLoaderThread(Path replayDir) {
		stopLoaderThread();
		loaderRunning.set(true);
		loaderThread = new Thread(() -> {
			Path chunksFile = replayDir.resolve("chunks.bin");
			try (RandomAccessFile raf = new RandomAccessFile(chunksFile.toFile(), "r")) {
				while (loaderRunning.get()) {
					if (readyChunks.remainingCapacity() <= 2) {
						Thread.sleep(15L);
						continue;
					}
					Long key = loadRequests.poll(50L, TimeUnit.MILLISECONDS);
					if (key == null) continue;
					ReplayStorage.ChunkIndexEntry entry = chunkIndex.get(key);
					if (entry == null) continue;
					try {
						ChunkSnapshot snap = ReplayStorage.loadChunkAt(raf, entry);
						while (loaderRunning.get() && !readyChunks.offer(snap, 50L, TimeUnit.MILLISECONDS)) {
							// Back-pressure keeps RAM bounded
						}
					} catch (IOException e) {
						LOGGER.warn("Failed to read chunk ({}, {})", ChunkSnapshot.keyX(key), ChunkSnapshot.keyZ(key), e);
					}
				}
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			} catch (IOException e) {
				LOGGER.error("Replay loader failed to open {}", chunksFile, e);
			}
		}, "ReplayX-ReplayLoader");
		loaderThread.setDaemon(true);
		loaderThread.setPriority(Thread.NORM_PRIORITY - 1);
		loaderThread.start();
	}

	private void stopLoaderThread() {
		loaderRunning.set(false);
		Thread t = loaderThread;
		loaderThread = null;
		if (t != null) {
			t.interrupt();
			try {
				t.join(1000L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private void restoreRenderDistance(Minecraft mc) {
		if (savedUserRenderDistance != null && mc != null && mc.options != null) {
			mc.options.renderDistance().set(savedUserRenderDistance);
			savedUserRenderDistance = null;
		}
	}

	private static float lerpAngle(float a, float b, float t) {
		float delta = ((b - a + 540.0f) % 360.0f) - 180.0f;
		return a + delta * t;
	}
}
