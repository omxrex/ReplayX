package com.replayx.recording;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure data snapshot of a captured chunk column, decoupled from Minecraft's main thread
 * so compression and disk writes run entirely on a background worker.
 */
public final class ChunkSnapshot {
	public final int chunkX;
	public final int chunkZ;
	public final int minSectionY;
	public final int sectionCount;
	public final SectionSnapshot[] sections;

	public ChunkSnapshot(int chunkX, int chunkZ, int minSectionY, SectionSnapshot[] sections) {
		this.chunkX = chunkX;
		this.chunkZ = chunkZ;
		this.minSectionY = minSectionY;
		this.sectionCount = sections.length;
		this.sections = sections;
	}

	public static long key(int cx, int cz) {
		return (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
	}

	public static int keyX(long key) {
		return (int) (key >> 32);
	}

	public static int keyZ(long key) {
		return (int) key;
	}

	public static final class SectionSnapshot {
		public final boolean empty;
		public final int nonEmptyBlockCount;
		public final List<String> palette;
		/**
		 * 4096 entries in Minecraft YZX order: index = (y << 8) | (z << 4) | x.
		 * Null when empty == true.
		 */
		public final int[] blockIndices;
		/**
		 * 64 biome ID strings in 4x4x4 order: (y << 4) | (z << 2) | x. May be null.
		 */
		public final String[] biomes;
		public final byte[] blockLight; // 2048 bytes or null
		public final byte[] skyLight;   // 2048 bytes or null

		public SectionSnapshot(
				boolean empty,
				int nonEmptyBlockCount,
				List<String> palette,
				int[] blockIndices,
				String[] biomes,
				byte[] blockLight,
				byte[] skyLight
		) {
			this.empty = empty;
			this.nonEmptyBlockCount = nonEmptyBlockCount;
			this.palette = palette != null ? palette : new ArrayList<>(0);
			this.blockIndices = blockIndices;
			this.biomes = biomes;
			this.blockLight = blockLight;
			this.skyLight = skyLight;
		}

		public static SectionSnapshot empty(String[] biomes, byte[] blockLight, byte[] skyLight) {
			return new SectionSnapshot(true, 0, null, null, biomes, blockLight, skyLight);
		}
	}
}
