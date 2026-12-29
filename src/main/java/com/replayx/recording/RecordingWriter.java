package com.replayx.recording;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Background disk writer for ReplayX.
 * Uses bounded queues so low-end Android devices (PojavLauncher) never spike RAM.
 * Compresses chunks and frame batches off the Minecraft render/client thread.
 */
public final class RecordingWriter implements AutoCloseable {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final int FRAME_BATCH_SIZE = 20; // flush every ~1 second of ticks

	private final Path directory;
	private final ReplayMetadata metadata;
	private final ArrayBlockingQueue<ChunkSnapshot> chunkQueue;
	private final ArrayBlockingQueue<FrameSnapshot> frameQueue;
	private final Set<Long> savedChunkKeys = Collections.synchronizedSet(new HashSet<>());
	private final AtomicBoolean running = new AtomicBoolean(true);
	private final AtomicInteger recordedChunks = new AtomicInteger(0);
	private final AtomicInteger maxCapturedRadius = new AtomicInteger(0);
	private final AtomicInteger serverViewLimit = new AtomicInteger(0);
	private final AtomicInteger durationTicks = new AtomicInteger(0);
	private final AtomicLong totalBytes = new AtomicLong(0);
	private final AtomicInteger droppedChunks = new AtomicInteger(0);
	private final Thread workerThread;

	private volatile int originChunkX;
	private volatile int originChunkZ;
	private volatile boolean originSet = false;

	public RecordingWriter(Path directory, ReplayMetadata metadata, int maxQueuedChunks) {
		this.directory = directory;
		this.metadata = metadata;
		this.chunkQueue = new ArrayBlockingQueue<>(Math.max(16, maxQueuedChunks));
		this.frameQueue = new ArrayBlockingQueue<>(200);
		this.workerThread = new Thread(this::runLoop, "ReplayX-Writer");
		this.workerThread.setDaemon(true);
		this.workerThread.setPriority(Thread.NORM_PRIORITY - 1);
	}

	public void start() throws IOException {
		Files.createDirectories(directory);
		ReplayStorage.writeMetadata(directory, metadata);
		this.workerThread.start();
	}

	public Path getDirectory() {
		return directory;
	}

	public ReplayMetadata getMetadata() {
		return metadata;
	}

	public boolean hasSavedChunk(int cx, int cz) {
		return savedChunkKeys.contains(ChunkSnapshot.key(cx, cz));
	}

	public int getRecordedChunksCount() {
		return recordedChunks.get();
	}

	public int getMaxCapturedRadius() {
		return maxCapturedRadius.get();
	}

	public int getServerViewLimit() {
		return serverViewLimit.get();
	}

	public void updateServerViewLimit(int limit) {
		if (limit > 0) {
			serverViewLimit.set(limit);
		}
	}

	public int getDurationTicks() {
		return durationTicks.get();
	}

	public long getTotalBytes() {
		return totalBytes.get();
	}

	public int getDroppedChunks() {
		return droppedChunks.get();
	}

	public int getPendingChunks() {
		return chunkQueue.size();
	}

	public boolean enqueueChunk(ChunkSnapshot snapshot, int playerChunkX, int playerChunkZ) {
		if (!running.get() || snapshot == null) return false;
		if (!originSet) {
			originChunkX = playerChunkX;
			originChunkZ = playerChunkZ;
			originSet = true;
		}
		long key = ChunkSnapshot.key(snapshot.chunkX, snapshot.chunkZ);
		if (savedChunkKeys.contains(key)) {
			return false;
		}
		if (!chunkQueue.offer(snapshot)) {
			droppedChunks.incrementAndGet();
			return false;
		}
		// Mark tentatively so we don't enqueue duplicates while background writer compresses it
		savedChunkKeys.add(key);
		return true;
	}

	public void enqueueFrame(FrameSnapshot frame) {
		if (!running.get() || frame == null) return;
		if (!originSet) {
			originChunkX = ((int) Math.floor(frame.px)) >> 4;
			originChunkZ = ((int) Math.floor(frame.pz)) >> 4;
			originSet = true;
		}
		durationTicks.set(frame.tick);
		// Avoid blocking main thread on slow storage
		frameQueue.offer(frame);
	}

	private void runLoop() {
		Path chunksPath = directory.resolve("chunks.bin");
		Path idxPath = directory.resolve("chunks.idx");
		Path framesPath = directory.resolve("frames.bin");

		long chunksOffset = 0L;
		long metaTimer = System.currentTimeMillis();
		List<FrameSnapshot> frameBatch = new ArrayList<>(FRAME_BATCH_SIZE);

		try (
				BufferedOutputStream chunksOut = new BufferedOutputStream(Files.newOutputStream(chunksPath), 16384);
				DataOutputStream idxOut = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(idxPath), 4096));
				DataOutputStream framesOut = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(framesPath), 8192))
		) {
			while (running.get() || !chunkQueue.isEmpty() || !frameQueue.isEmpty()) {
				boolean didWork = false;

				// 1. Drain up to 4 chunks per iteration to stay responsive to frames & shutdown
				for (int i = 0; i < 4; i++) {
					ChunkSnapshot snap = chunkQueue.poll();
					if (snap == null) break;
					didWork = true;
					try {
						byte[] compressed = ReplayStorage.encodeAndCompressChunk(snap);
						chunksOut.write(compressed);
						long offset = chunksOffset;
						int len = compressed.length;
						chunksOffset += len;

						idxOut.writeLong(ChunkSnapshot.key(snap.chunkX, snap.chunkZ));
						idxOut.writeLong(offset);
						idxOut.writeInt(len);

						totalBytes.addAndGet(len + 20L);
						recordedChunks.incrementAndGet();

						int dx = Math.abs(snap.chunkX - originChunkX);
						int dz = Math.abs(snap.chunkZ - originChunkZ);
						int radius = Math.min(metadata.recordingDistance, Math.max(dx, dz));
						maxCapturedRadius.accumulateAndGet(radius, Math::max);
					} catch (Exception e) {
						LOGGER.warn("Failed to compress chunk ({}, {})", snap.chunkX, snap.chunkZ, e);
						savedChunkKeys.remove(ChunkSnapshot.key(snap.chunkX, snap.chunkZ));
					}
				}

				// 2. Drain frames into batch
				FrameSnapshot frame;
				while ((frame = frameQueue.poll()) != null) {
					didWork = true;
					frameBatch.add(frame);
					if (frameBatch.size() >= FRAME_BATCH_SIZE) {
						flushFrameBatch(framesOut, frameBatch);
					}
				}

				// 3. Periodically flush metadata & buffers (every 1.5s)
				long now = System.currentTimeMillis();
				if (now - metaTimer >= 1500L) {
					if (!frameBatch.isEmpty()) {
						flushFrameBatch(framesOut, frameBatch);
					}
					chunksOut.flush();
					idxOut.flush();
					framesOut.flush();
					syncMetadataToDisk();
					metaTimer = now;
				}

				if (!didWork) {
					ChunkSnapshot waitChunk = chunkQueue.poll(40, TimeUnit.MILLISECONDS);
					if (waitChunk != null) {
						// Re-process on next loop pass by compressing immediately
						try {
							byte[] compressed = ReplayStorage.encodeAndCompressChunk(waitChunk);
							chunksOut.write(compressed);
							idxOut.writeLong(ChunkSnapshot.key(waitChunk.chunkX, waitChunk.chunkZ));
							idxOut.writeLong(chunksOffset);
							idxOut.writeInt(compressed.length);
							chunksOffset += compressed.length;
							totalBytes.addAndGet(compressed.length + 20L);
							recordedChunks.incrementAndGet();

							int dx = Math.abs(waitChunk.chunkX - originChunkX);
							int dz = Math.abs(waitChunk.chunkZ - originChunkZ);
							int radius = Math.min(metadata.recordingDistance, Math.max(dx, dz));
							maxCapturedRadius.accumulateAndGet(radius, Math::max);
						} catch (Exception e) {
							LOGGER.warn("Failed to compress chunk ({}, {})", waitChunk.chunkX, waitChunk.chunkZ, e);
							savedChunkKeys.remove(ChunkSnapshot.key(waitChunk.chunkX, waitChunk.chunkZ));
						}
					}
				}
			}

			// Final flush on shutdown
			if (!frameBatch.isEmpty()) {
				flushFrameBatch(framesOut, frameBatch);
			}
			chunksOut.flush();
			idxOut.flush();
			framesOut.flush();
			syncMetadataToDisk();
		} catch (Exception e) {
			LOGGER.error("RecordingWriter fatal error for {}", directory, e);
		}
	}

	private void flushFrameBatch(DataOutputStream framesOut, List<FrameSnapshot> batch) throws IOException {
		byte[] compressed = ReplayStorage.encodeAndCompressFrameBatch(batch);
		framesOut.writeInt(compressed.length);
		framesOut.write(compressed);
		totalBytes.addAndGet(4L + compressed.length);
		batch.clear();
	}

	private void syncMetadataToDisk() {
		metadata.durationTicks = durationTicks.get();
		metadata.recordedChunksCount = recordedChunks.get();
		metadata.maxCapturedRadius = maxCapturedRadius.get();
		metadata.serverViewDistanceLimit = serverViewLimit.get();
		metadata.totalBytes = totalBytes.get();
		try {
			ReplayStorage.writeMetadata(directory, metadata);
		} catch (IOException e) {
			LOGGER.warn("Failed to update replay metadata", e);
		}
	}

	@Override
	public void close() {
		if (!running.compareAndSet(true, false)) {
			return;
		}
		try {
			workerThread.join(6000L);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		syncMetadataToDisk();
	}
}
