package com.replayx.recording;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Extracts a thread-safe, pure-data ChunkSnapshot from a live Minecraft LevelChunk.
 * Runs quickly using integer state IDs / local palette maps and copies only raw arrays.
 */
public final class ChunkSnapshotExtractor {
	private ChunkSnapshotExtractor() {
	}

	public static ChunkSnapshot extract(LevelChunk chunk, LevelLightEngine lightEngine) {
		int cx = chunk.getPos().x();
		int cz = chunk.getPos().z();
		int minSectionY = chunk.getMinY() >> 4;
		LevelChunkSection[] sections = chunk.getSections();
		ChunkSnapshot.SectionSnapshot[] snapshots = new ChunkSnapshot.SectionSnapshot[sections.length];

		LayerLightEventListener blockLightListener = lightEngine != null ? lightEngine.getLayerListener(LightLayer.BLOCK) : null;
		LayerLightEventListener skyLightListener = lightEngine != null ? lightEngine.getLayerListener(LightLayer.SKY) : null;

		for (int s = 0; s < sections.length; s++) {
			LevelChunkSection sec = sections[s];
			int secY = minSectionY + s;
			SectionPos secPos = SectionPos.of(cx, secY, cz);

			byte[] blockLight = copyLightLayer(blockLightListener, secPos);
			byte[] skyLight = copyLightLayer(skyLightListener, secPos);

			if (sec == null || sec.hasOnlyAir()) {
				String[] biomes = extractBiomes(sec);
				snapshots[s] = ChunkSnapshot.SectionSnapshot.empty(biomes, blockLight, skyLight);
				continue;
			}

			List<String> palette = new ArrayList<>();
			Map<BlockState, Integer> paletteMap = new HashMap<>();
			int[] indices = new int[4096];
			int nonEmpty = 0;

			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					int rowBase = (y << 8) | (z << 4);
					for (int x = 0; x < 16; x++) {
						BlockState state = sec.getBlockState(x, y, z);
						if (!state.isAir()) {
							nonEmpty++;
						}
						Integer idx = paletteMap.get(state);
						if (idx == null) {
							idx = palette.size();
							paletteMap.put(state, idx);
							palette.add(BlockStateParser.serialize(state));
						}
						indices[rowBase | x] = idx;
					}
				}
			}

			String[] biomes = extractBiomes(sec);
			if (nonEmpty == 0) {
				snapshots[s] = ChunkSnapshot.SectionSnapshot.empty(biomes, blockLight, skyLight);
			} else {
				snapshots[s] = new ChunkSnapshot.SectionSnapshot(false, nonEmpty, palette, indices, biomes, blockLight, skyLight);
			}
		}

		return new ChunkSnapshot(cx, cz, minSectionY, snapshots);
	}

	private static String[] extractBiomes(LevelChunkSection sec) {
		if (sec == null) return null;
		String[] out = new String[64];
		for (int y = 0; y < 4; y++) {
			for (int z = 0; z < 4; z++) {
				for (int x = 0; x < 4; x++) {
					Holder<Biome> holder = sec.getNoiseBiome(x, y, z);
					String id = holder.unwrapKey()
							.map(ResourceKey::identifier)
							.map(Object::toString)
							.orElse("minecraft:plains");
					out[(y << 4) | (z << 2) | x] = id;
				}
			}
		}
		return out;
	}

	private static byte[] copyLightLayer(LayerLightEventListener listener, SectionPos pos) {
		if (listener == null) return null;
		DataLayer layer = listener.getDataLayerData(pos);
		if (layer == null || layer.isEmpty()) return null;
		byte[] src = layer.getData();
		if (src == null || src.length != 2048) return null;
		byte[] copy = new byte[2048];
		System.arraycopy(src, 0, copy, 0, 2048);
		return copy;
	}
}
