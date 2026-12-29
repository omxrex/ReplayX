package com.replayx.recording;

import org.junit.Test;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class ReplayStorageTest {
	private static ChunkSnapshot sampleChunk(int cx, int cz) {
		List<String> palette = Arrays.asList("minecraft:stone", "minecraft:air", "minecraft:grass_block");
		int[] indices = new int[4096];
		for (int i = 0; i < indices.length; i++) indices[i] = i % 3;
		String[] biomes = new String[64];
		for (int i = 0; i < biomes.length; i++) biomes[i] = i < 32 ? "minecraft:plains" : "minecraft:forest";
		byte[] blockLight = new byte[2048];
		byte[] skyLight = new byte[2048];
		Arrays.fill(skyLight, (byte) 15);

		ChunkSnapshot.SectionSnapshot[] sections = {
				new ChunkSnapshot.SectionSnapshot(false, 2730, palette, indices, biomes, blockLight, skyLight),
				ChunkSnapshot.SectionSnapshot.empty(biomes, blockLight, skyLight)
		};
		return new ChunkSnapshot(cx, cz, -64, sections);
	}

	@Test
	public void chunkCompressionRoundTrip() throws Exception {
		ChunkSnapshot original = sampleChunk(7, -3);
		byte[] compressed = ReplayStorage.encodeAndCompressChunk(original);
		assertTrue(compressed.length > 0);
		ChunkSnapshot decoded = ReplayStorage.readCompressedChunk(compressed);
		assertEquals(7, decoded.chunkX);
		assertEquals(-3, decoded.chunkZ);
		assertEquals(-64, decoded.minSectionY);
		assertEquals(2, decoded.sectionCount);
		assertFalse(decoded.sections[0].empty);
		assertEquals(2730, decoded.sections[0].nonEmptyBlockCount);
		assertEquals(original.sections[0].palette, decoded.sections[0].palette);
		assertArrayEquals(original.sections[0].blockIndices, decoded.sections[0].blockIndices);
		assertArrayEquals(original.sections[0].biomes, decoded.sections[0].biomes);
		assertArrayEquals(original.sections[0].blockLight, decoded.sections[0].blockLight);
		assertArrayEquals(original.sections[0].skyLight, decoded.sections[0].skyLight);
		assertTrue(decoded.sections[1].empty);
		assertArrayEquals(original.sections[1].biomes, decoded.sections[1].biomes);
		assertEquals(ChunkSnapshot.key(7, -3), ChunkSnapshot.key(decoded.chunkX, decoded.chunkZ));
		assertEquals(7, ChunkSnapshot.keyX(ChunkSnapshot.key(7, -3)));
		assertEquals(-3, ChunkSnapshot.keyZ(ChunkSnapshot.key(7, -3)));
	}

	@Test(expected = IOException.class)
	public void invalidChunkMagicRejected() throws Exception {
		ReplayStorage.readCompressedChunk(new byte[]{0, 0, 0, 1});
	}

	@Test
	public void frameBatchCompressionRoundTrip() throws Exception {
		List<FrameSnapshot> frames = new ArrayList<>();
		frames.add(new FrameSnapshot(0, 1.5, 64, -2.5, 90, -12, 45, (byte) 0b101,
				"minecraft:diamond_sword", "",
				List.of(new FrameSnapshot.BlockChange(1, 2, 3, "minecraft:stone")),
				List.of(new FrameSnapshot.EntitySnapshot(42, "minecraft:cow", 3.5, 64, 7, 15, -5, (byte) 1))));
		frames.add(new FrameSnapshot(20, 4.25, 65, 0.5, 180, 0, 180, (byte) 0,
				"", "minecraft:shield", Collections.emptyList(), Collections.emptyList()));

		byte[] compressed = ReplayStorage.encodeAndCompressFrameBatch(frames);
		List<FrameSnapshot> decoded = ReplayStorage.readFrameBatch(compressed);
		assertEquals(2, decoded.size());
		FrameSnapshot a = decoded.get(0);
		assertEquals(0, a.tick);
		assertEquals(1.5, a.px, 0.0001);
		assertEquals(90, a.yaw, 0.0001);
		assertEquals((byte) 0b101, a.flags);
		assertEquals("minecraft:diamond_sword", a.mainHandItem);
		assertEquals(1, a.blockChanges.size());
		assertEquals(3, a.blockChanges.get(0).z);
		assertEquals("minecraft:stone", a.blockChanges.get(0).blockState);
		assertEquals(1, a.entities.size());
		assertEquals(42, a.entities.get(0).id);
		assertEquals("minecraft:cow", a.entities.get(0).typeId);
		assertEquals(3.5, a.entities.get(0).x, 0.0001);
		assertEquals("minecraft:shield", decoded.get(1).offHandItem);
	}

	@Test
	public void framedFileChunkIndexAndMetadataLifecycle() throws Exception {
		Path gameDir = Files.createTempDirectory("replayx-storage");
		try {
			Path replayDir = ReplayStorage.getRecordingsRoot(gameDir).resolve("test-replay");
			Files.createDirectories(replayDir);

			List<byte[]> batches = new ArrayList<>();
			batches.add(ReplayStorage.encodeAndCompressFrameBatch(List.of(
					new FrameSnapshot(0, 0, 64, 0, 0, 0, 0, (byte) 1, "", "", List.of(), List.of()))));
			batches.add(ReplayStorage.encodeAndCompressFrameBatch(List.of(
					new FrameSnapshot(20, 2, 64, 4, 45, 0, 45, (byte) 1, "", "", List.of(), List.of()))));
			try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(replayDir.resolve("frames.bin")))) {
				for (byte[] b : batches) {
					out.writeInt(b.length);
					out.write(b);
				}
			}
			assertEquals(2, ReplayStorage.loadAllFrames(replayDir).size());
			assertEquals(4.0, ReplayStorage.loadAllFrames(replayDir).get(1).pz, 0.0001);

			byte[] compressedChunk = ReplayStorage.encodeAndCompressChunk(sampleChunk(1, 2));
			long key = ChunkSnapshot.key(1, 2);
			try (RandomAccessFile chunks = new RandomAccessFile(replayDir.resolve("chunks.bin").toFile(), "rw");
				 DataOutputStream idx = new DataOutputStream(Files.newOutputStream(replayDir.resolve("chunks.idx")))) {
				long offset = chunks.length();
				chunks.seek(offset);
				chunks.write(compressedChunk);
				idx.writeLong(key);
				idx.writeLong(offset);
				idx.writeInt(compressedChunk.length);
			}
			Map<Long, ReplayStorage.ChunkIndexEntry> index = ReplayStorage.readChunkIndex(replayDir);
			assertEquals(1, index.size());
			try (RandomAccessFile chunks = new RandomAccessFile(replayDir.resolve("chunks.bin").toFile(), "r")) {
				assertEquals(1, ReplayStorage.loadChunkAt(chunks, index.get(key)).chunkX);
			}

			ReplayMetadata meta = new ReplayMetadata();
			meta.id = "test-replay";
			meta.name = "Test";
			meta.createdAtMs = 123456L;
			meta.durationTicks = 40;
			ReplayStorage.writeMetadata(replayDir, meta);
			assertTrue(Files.exists(replayDir.resolve("meta.json")));
			assertFalse(Files.exists(replayDir.resolve("meta.json.tmp")));

			List<ReplayStorage.ReplayEntry> listed = ReplayStorage.listReplays(gameDir);
			assertEquals(1, listed.size());
			assertEquals("test-replay", listed.get(0).metadata.id);
			assertTrue(listed.get(0).metadata.totalBytes > 0);
			assertEquals("0:02", listed.get(0).metadata.formattedDuration());
			assertTrue(listed.get(0).metadata.formattedStorage().endsWith("KB")
					|| listed.get(0).metadata.formattedStorage().endsWith("MB"));

			assertTrue(ReplayStorage.deleteReplay(replayDir));
			assertTrue(ReplayStorage.listReplays(gameDir).isEmpty());
		} finally {
			com.replayx.TestFiles.deleteTree(gameDir);
		}
	}
}
