package com.replayx.render;

import org.jcodec.codecs.h264.H264Encoder;
import org.jcodec.codecs.h264.encode.RateControl;
import org.jcodec.codecs.h264.io.model.SliceType;
import org.jcodec.common.Codec;
import org.jcodec.common.Format;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Picture;
import org.jcodec.common.model.Rational;
import org.jcodec.common.model.Size;
import org.jcodec.api.SequenceEncoder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Pure-Java built-in H.264 MP4 encoder powered by bundled JCodec (0.2.5).
 * Works on desktop and Android/PojavLauncher with zero native binaries or external FFmpeg!
 * The video quality setting drives a real H.264 rate controller (QP + target bits/macroblock).
 */
public final class JCodecEncoder implements VideoEncoder {
	private final SeekableByteChannel channel;
	private final SequenceEncoder encoder;
	private final int width;
	private final int height;
	private final Picture rgbPic;
	private boolean closed = false;

	public JCodecEncoder(Path outputFile, int width, int height, int fps, VideoRenderSettings.Quality quality) throws IOException {
		this.width = (width & ~1);
		this.height = (height & ~1);
		if (outputFile.getParent() != null) {
			Files.createDirectories(outputFile.getParent());
		}
		this.channel = NIOUtils.writableChannel(outputFile.toFile());
		this.encoder = new SequenceEncoder(channel, Rational.R(Math.max(1, fps), 1), Format.MOV, Codec.H264, null);
		applyQuality(quality, fps);
		this.rgbPic = Picture.create(this.width, this.height, ColorSpace.RGB);
	}

	/**
	 * SequenceEncoder constructs a default DumbRateControl internally; swap in our
	 * quality-aware H264Encoder (JCodec is version-locked to 0.2.5 in build.gradle).
	 */
	private void applyQuality(VideoRenderSettings.Quality quality, int fps) {
		try {
			Field sinkField = SequenceEncoder.class.getDeclaredField("sink");
			sinkField.setAccessible(true);
			Object sink = sinkField.get(encoder);
			if (sink == null) return;
			Field encField = sink.getClass().getDeclaredField("videoEncoder");
			encField.setAccessible(true);
			H264Encoder tuned = new H264Encoder(new QualityRateControl(quality, width, height, fps));
			tuned.setKeyInterval(Math.max(10, fps * 2));
			encField.set(sink, tuned);
		} catch (Throwable t) {
			// Keep JCodec's default encoder if the internal field layout ever changes
		}
	}

	@Override
	public String getName() {
		return "Built-in JCodec (H.264 MP4)";
	}

	@Override
	public void writeFrameRgb(byte[] rgb24, int srcW, int srcH) throws IOException {
		if (closed) throw new IOException("Encoder already closed");
		byte[] frame = (srcW == width && srcH == height)
				? rgb24
				: VideoEncoder.scaleRgb24(rgb24, srcW, srcH, width, height);

		byte[] dst = rgbPic.getPlaneData(0);
		int pixels = width * height;
		for (int i = 0; i < pixels; i++) {
			int s = i * 3;
			// JCodec ColorSpace.RGB expects signed bytes offset by -128
			dst[s]     = (byte) ((frame[s] & 0xFF) - 128);
			dst[s + 1] = (byte) ((frame[s + 1] & 0xFF) - 128);
			dst[s + 2] = (byte) ((frame[s + 2] & 0xFF) - 128);
		}
		encoder.encodeNativeFrame(rgbPic);
	}

	@Override
	public void close() throws IOException {
		if (closed) return;
		closed = true;
		try {
			encoder.finish();
		} finally {
			NIOUtils.closeQuietly(channel);
		}
	}

	/**
	 * Adaptive QP rate controller mapping ReplayX's Low/Medium/High/Ultra to real H.264 bitrate.
	 * JCodec calls accept() once per macroblock with its encoded bit count and adds the returned
	 * delta to a per-slice QP offset; the accumulated delta is clamped so QP always stays in [4, 51].
	 */
	private static final class QualityRateControl implements RateControl {
		private final int baseQp;
		private final int maxQpDelta;
		private final int minQpDelta;
		private final int bitsPerMb;
		private int totalQpDelta;
		private boolean justSwitched;

		QualityRateControl(VideoRenderSettings.Quality quality, int width, int height, int fps) {
			this.baseQp = switch (quality) {
				case LOW -> 32;
				case MEDIUM -> 27;
				case HIGH -> 23;
				case ULTRA -> 18;
			};
			// P-slices receive +5 QP in startPicture; leave headroom below the H.264 limit of 51.
			this.maxQpDelta = Math.max(0, 51 - (baseQp + 5));
			this.minQpDelta = -(baseQp - 4);
			int mb = Math.max(1, ((width + 15) / 16) * ((height + 15) / 16));
			double resScale = mb / 3600.0; // 1280x720 = 3600 macroblocks
			double targetBitrate = quality.targetKbps * 1000.0 * Math.max(0.25, Math.min(8.0, resScale));
			this.bitsPerMb = (int) Math.max(24, Math.min(3200,
					(targetBitrate / Math.max(1, fps)) / mb));
		}

		@Override
		public int startPicture(Size size, int mbCount, SliceType type) {
			this.totalQpDelta = 0;
			this.justSwitched = false;
			return baseQp + (type == SliceType.P ? 5 : 0);
		}

		@Override
		public int initialQpDelta() {
			return 0;
		}

		@Override
		public int accept(int mbBits) {
			if (mbBits >= bitsPerMb) {
				if (totalQpDelta >= maxQpDelta) return 0;
				totalQpDelta++;
				justSwitched = true;
				return 1;
			}
			if (totalQpDelta > minQpDelta && !justSwitched
					&& bitsPerMb - mbBits > bitsPerMb / 3) {
				totalQpDelta--;
				justSwitched = true;
				return -1;
			}
			justSwitched = false;
			return 0;
		}
	}
}
