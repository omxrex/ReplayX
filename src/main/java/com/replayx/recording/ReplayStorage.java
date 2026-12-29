package com.replayx.recording;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Low-memory, disk-backed replay storage using fast Deflate compression.
 * Layout per replay directory:
 *  - meta.json   : Replay metadata & live counters (atomically updated)
 *  - chunks.bin  : Append-only Deflate-compressed chunk columns
 *  - chunks.idx  : Fixed 20-byte index records (long chunkKey, long offset, int length)
 *  - frames.bin  : Framed Deflate-compressed tick stream (player perspective, block deltas, entities)
 */
public final class ReplayStorage {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int CHUNK_MAGIC = 0x4652434B; // "FRCK"
	private static final int FRAME_MAGIC = 0x4652464D; // "FRFM"

	private ReplayStorage() {
	}

	public static Path getRecordingsRoot(Path gameDir) {
		Path root = gameDir.resolve("replayx");
		try {
			Files.createDirectories(root);
		} catch (IOException e) {
			LOGGER.error("Failed to create replayx directory", e);
		}
		return root;
	}

	public static List<ReplayEntry> listReplays(Path gameDir) {
		Path root = getRecordingsRoot(gameDir);
		List<ReplayEntry> out = new ArrayList<>();
		if (!Files.isDirectory(root)) {
			return out;
		}
		try (Stream<Path> stream = Files.list(root)) {
			stream.filter(Files::isDirectory)
					.filter(p -> !p.getFileName().toString().startsWith("."))
					.forEach(dir -> {
						Path metaPath = dir.resolve("meta.json");
						if (!Files.exists(metaPath)) return;
						try (Reader reader = Files.newBufferedReader(metaPath)) {
							ReplayMetadata meta = GSON.fromJson(reader, ReplayMetadata.class);
							if (meta != null && meta.id != null) {
								meta.totalBytes = computeDirectorySize(dir);
								out.add(new ReplayEntry(dir, meta));
							}
						} catch (Exception e) {
							LOGGER.warn("Skipping unreadable replay metadata: {}", metaPath, e);
						}
					});
		} catch (IOException e) {
			LOGGER.error("Failed to list replays", e);
		}
		out.sort(Comparator.comparingLong((ReplayEntry e) -> e.metadata.createdAtMs).reversed());
		return out;
	}

	public static long computeDirectorySize(Path dir) {
		if (!Files.exists(dir)) return 0L;
		long[] sum = {0L};
		try (Stream<Path> walk = Files.walk(dir)) {
			walk.filter(Files::isRegularFile).forEach(p -> {
				try {
					sum[0] += Files.size(p);
				} catch (IOException ignored) {
				}
			});
		} catch (IOException ignored) {
		}
		return sum[0];
	}

	public static boolean deleteReplay(Path dir) {
		if (dir == null || !Files.exists(dir)) return false;
		try (Stream<Path> walk = Files.walk(dir)) {
			List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
			for (Path p : paths) {
				Files.deleteIfExists(p);
			}
			return true;
		} catch (IOException e) {
			LOGGER.error("Failed to delete replay {}", dir, e);
			return false;
		}
	}

	public static void writeMetadata(Path dir, ReplayMetadata meta) throws IOException {
		Files.createDirectories(dir);
		Path target = dir.resolve("meta.json");
		Path temp = dir.resolve("meta.json.tmp");
		try (Writer writer = Files.newBufferedWriter(temp)) {
			GSON.toJson(meta, writer);
		}
		try {
			Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public static byte[] encodeAndCompressChunk(ChunkSnapshot chunk) throws IOException {
		ByteArrayOutputStream raw = new ByteArrayOutputStream(8192);
		Deflater deflater = new Deflater(Deflater.BEST_SPEED);
		try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(raw, deflater, 2048))) {
			out.writeInt(CHUNK_MAGIC);
			out.writeInt(chunk.chunkX);
			out.writeInt(chunk.chunkZ);
			out.writeInt(chunk.minSectionY);
			out.writeInt(chunk.sectionCount);
			for (ChunkSnapshot.SectionSnapshot sec : chunk.sections) {
				out.writeBoolean(sec.empty);
				if (!sec.empty) {
					out.writeShort(sec.nonEmptyBlockCount);
					int paletteSize = sec.palette.size();
					out.writeInt(paletteSize);
					for (String state : sec.palette) {
						out.writeUTF(state);
					}
					if (paletteSize <= 256) {
						out.writeByte(1);
						for (int i = 0; i < 4096; i++) {
							out.writeByte(sec.blockIndices[i] & 0xFF);
						}
					} else {
						out.writeByte(2);
						for (int i = 0; i < 4096; i++) {
							out.writeShort(sec.blockIndices[i] & 0xFFFF);
						}
					}
				}
				// Biomes (optional 64 entries)
				boolean hasBiomes = sec.biomes != null && sec.biomes.length == 64;
				out.writeBoolean(hasBiomes);
				if (hasBiomes) {
					// Deduplicate per section with local biome palette for high compression
					Map<String, Integer> biomeMap = new LinkedHashMap<>();
					List<String> biomePalette = new ArrayList<>();
					byte[] biomeIdx = new byte[64];
					for (int i = 0; i < 64; i++) {
						String id = sec.biomes[i] != null ? sec.biomes[i] : "minecraft:plains";
						Integer existing = biomeMap.get(id);
						if (existing == null) {
							existing = biomePalette.size();
							biomeMap.put(id, existing);
							biomePalette.add(id);
						}
						biomeIdx[i] = (byte) (existing & 0xFF);
					}
					out.writeByte(biomePalette.size());
					for (String b : biomePalette) {
						out.writeUTF(b);
					}
					out.write(biomeIdx);
				}
				boolean hasBlockLight = sec.blockLight != null && sec.blockLight.length == 2048;
				out.writeBoolean(hasBlockLight);
				if (hasBlockLight) out.write(sec.blockLight);
				boolean hasSkyLight = sec.skyLight != null && sec.skyLight.length == 2048;
				out.writeBoolean(hasSkyLight);
				if (hasSkyLight) out.write(sec.skyLight);
			}
			out.flush();
		} finally {
			deflater.end();
		}
		return raw.toByteArray();
	}

	public static ChunkSnapshot readCompressedChunk(byte[] compressed) throws IOException {
		Inflater inflater = new Inflater();
		try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(compressed), inflater, 2048))) {
			int magic = in.readInt();
			if (magic != CHUNK_MAGIC) {
				throw new IOException("Invalid chunk record magic: " + Integer.toHexString(magic));
			}
			int cx = in.readInt();
			int cz = in.readInt();
			int minSectionY = in.readInt();
			int sectionCount = in.readInt();
			ChunkSnapshot.SectionSnapshot[] sections = new ChunkSnapshot.SectionSnapshot[sectionCount];
			for (int s = 0; s < sectionCount; s++) {
				boolean empty = in.readBoolean();
				int nonEmpty = 0;
				List<String> palette = null;
				int[] indices = null;
				if (!empty) {
					nonEmpty = in.readUnsignedShort();
					int paletteSize = in.readInt();
					palette = new ArrayList<>(paletteSize);
					for (int p = 0; p < paletteSize; p++) {
						palette.add(in.readUTF());
					}
					int width = in.readUnsignedByte();
					indices = new int[4096];
					if (width == 1) {
						for (int i = 0; i < 4096; i++) {
							indices[i] = in.readUnsignedByte();
						}
					} else {
						for (int i = 0; i < 4096; i++) {
							indices[i] = in.readUnsignedShort();
						}
					}
				}
				String[] biomes = null;
				if (in.readBoolean()) {
					int bCount = in.readUnsignedByte();
					String[] bPal = new String[bCount];
					for (int p = 0; p < bCount; p++) {
						bPal[p] = in.readUTF();
					}
					biomes = new String[64];
					for (int i = 0; i < 64; i++) {
						int idx = in.readUnsignedByte();
						biomes[i] = idx < bPal.length ? bPal[idx] : "minecraft:plains";
					}
				}
				byte[] blockLight = null;
				if (in.readBoolean()) {
					blockLight = in.readNBytes(2048);
				}
				byte[] skyLight = null;
				if (in.readBoolean()) {
					skyLight = in.readNBytes(2048);
				}
				sections[s] = new ChunkSnapshot.SectionSnapshot(empty, nonEmpty, palette, indices, biomes, blockLight, skyLight);
			}
			return new ChunkSnapshot(cx, cz, minSectionY, sections);
		} finally {
			inflater.end();
		}
	}

	public static byte[] encodeAndCompressFrameBatch(List<FrameSnapshot> frames) throws IOException {
		ByteArrayOutputStream raw = new ByteArrayOutputStream(2048);
		Deflater deflater = new Deflater(Deflater.BEST_SPEED);
		try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(raw, deflater, 1024))) {
			out.writeInt(FRAME_MAGIC);
			out.writeInt(frames.size());
			for (FrameSnapshot f : frames) {
				out.writeInt(f.tick);
				out.writeDouble(f.px);
				out.writeDouble(f.py);
				out.writeDouble(f.pz);
				out.writeFloat(f.yaw);
				out.writeFloat(f.pitch);
				out.writeFloat(f.headYaw);
				out.writeByte(f.flags);
				out.writeUTF(f.mainHandItem);
				out.writeUTF(f.offHandItem);

				int bcCount = f.blockChanges != null ? f.blockChanges.size() : 0;
				out.writeInt(bcCount);
				if (bcCount > 0) {
					for (FrameSnapshot.BlockChange bc : f.blockChanges) {
						out.writeInt(bc.x);
						out.writeInt(bc.y);
						out.writeInt(bc.z);
						out.writeUTF(bc.blockState);
					}
				}

				int entCount = f.entities != null ? f.entities.size() : 0;
				out.writeInt(entCount);
				if (entCount > 0) {
					for (FrameSnapshot.EntitySnapshot ent : f.entities) {
						out.writeInt(ent.id);
						out.writeUTF(ent.typeId);
						out.writeDouble(ent.x);
						out.writeDouble(ent.y);
						out.writeDouble(ent.z);
						out.writeFloat(ent.yaw);
						out.writeFloat(ent.pitch);
						out.writeByte(ent.flags);
					}
				}
			}
			out.flush();
		} finally {
			deflater.end();
		}
		return raw.toByteArray();
	}

	public static List<FrameSnapshot> readFrameBatch(byte[] compressed) throws IOException {
		Inflater inflater = new Inflater();
		try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(compressed), inflater, 1024))) {
			int magic = in.readInt();
			if (magic != FRAME_MAGIC) {
				throw new IOException("Invalid frame batch magic: " + Integer.toHexString(magic));
			}
			int count = in.readInt();
			List<FrameSnapshot> list = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				int tick = in.readInt();
				double px = in.readDouble();
				double py = in.readDouble();
				double pz = in.readDouble();
				float yaw = in.readFloat();
				float pitch = in.readFloat();
				float headYaw = in.readFloat();
				byte flags = in.readByte();
				String mainHand = in.readUTF();
				String offHand = in.readUTF();

				int bcCount = in.readInt();
				List<FrameSnapshot.BlockChange> bcs = bcCount > 0 ? new ArrayList<>(bcCount) : Collections.emptyList();
				for (int b = 0; b < bcCount; b++) {
					bcs.add(new FrameSnapshot.BlockChange(in.readInt(), in.readInt(), in.readInt(), in.readUTF()));
				}

				int entCount = in.readInt();
				List<FrameSnapshot.EntitySnapshot> ents = entCount > 0 ? new ArrayList<>(entCount) : Collections.emptyList();
				for (int e = 0; e < entCount; e++) {
					ents.add(new FrameSnapshot.EntitySnapshot(
							in.readInt(), in.readUTF(),
							in.readDouble(), in.readDouble(), in.readDouble(),
							in.readFloat(), in.readFloat(), in.readByte()
					));
				}
				list.add(new FrameSnapshot(tick, px, py, pz, yaw, pitch, headYaw, flags, mainHand, offHand, bcs, ents));
			}
			return list;
		} finally {
			inflater.end();
		}
	}

	/**
	 * Reads the chunk offset index (20 bytes/entry). Tiny in RAM even at 32-chunk radius (~84 KB).
	 */
	public static Map<Long, ChunkIndexEntry> readChunkIndex(Path replayDir) throws IOException {
		Path idxPath = replayDir.resolve("chunks.idx");
		Map<Long, ChunkIndexEntry> map = new HashMap<>();
		if (!Files.exists(idxPath)) return map;
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(idxPath), 8192))) {
			while (true) {
				try {
					long key = in.readLong();
					long offset = in.readLong();
					int length = in.readInt();
					map.put(key, new ChunkIndexEntry(offset, length));
				} catch (EOFException eof) {
					break;
				}
			}
		}
		return map;
	}

	public static ChunkSnapshot loadChunkAt(RandomAccessFile chunksFile, ChunkIndexEntry entry) throws IOException {
		byte[] buf = new byte[entry.length];
		chunksFile.seek(entry.offset);
		chunksFile.readFully(buf);
		return readCompressedChunk(buf);
	}

	public static List<FrameSnapshot> loadAllFrames(Path replayDir) throws IOException {
		Path framesPath = replayDir.resolve("frames.bin");
		List<FrameSnapshot> all = new ArrayList<>();
		if (!Files.exists(framesPath)) return all;
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(framesPath), 16384))) {
			while (true) {
				int batchLen;
				try {
					batchLen = in.readInt();
				} catch (EOFException eof) {
					break;
				}
				if (batchLen <= 0 || batchLen > 32 * 1024 * 1024) break;
				byte[] buf = new byte[batchLen];
				in.readFully(buf);
				all.addAll(readFrameBatch(buf));
			}
		}
		return all;
	}

	public static final class ChunkIndexEntry {
		public final long offset;
		public final int length;

		public ChunkIndexEntry(long offset, int length) {
			this.offset = offset;
			this.length = length;
		}
	}

	public static final class ReplayEntry {
		public final Path directory;
		public final ReplayMetadata metadata;

		public ReplayEntry(Path directory, ReplayMetadata metadata) {
			this.directory = directory;
			this.metadata = metadata;
		}
	}
}
