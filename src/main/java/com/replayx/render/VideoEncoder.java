package com.replayx.render;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public interface VideoEncoder extends AutoCloseable {
	String getName();
	void writeFrameRgb(byte[] rgb24, int width, int height) throws IOException;
	@Override
	void close() throws IOException;

	/**
	 * Bilinear scales a packed RGB24 buffer from srcW x srcH to dstW x dstH.
	 * Fast integer math optimized for low-end CPUs (no heavy object allocations per pixel).
	 */
	static byte[] scaleRgb24(byte[] src, int srcW, int srcH, int dstW, int dstH) {
		if (srcW == dstW && srcH == dstH) {
			return src;
		}
		byte[] dst = new byte[dstW * dstH * 3];
		float xRatio = (srcW - 1) / (float) Math.max(1, dstW - 1);
		float yRatio = (srcH - 1) / (float) Math.max(1, dstH - 1);

		for (int y = 0; y < dstH; y++) {
			float gy = y * yRatio;
			int y0 = (int) gy;
			int y1 = Math.min(srcH - 1, y0 + 1);
			float fy = gy - y0;
			int invFy = (int) ((1.0f - fy) * 256.0f);
			int fyi = 256 - invFy;

			int row0 = y0 * srcW * 3;
			int row1 = y1 * srcW * 3;
			int dstRow = y * dstW * 3;

			for (int x = 0; x < dstW; x++) {
				float gx = x * xRatio;
				int x0 = (int) gx;
				int x1 = Math.min(srcW - 1, x0 + 1);
				int invFx = (int) ((1.0f - (gx - x0)) * 256.0f);
				int fxi = 256 - invFx;

				int i00 = row0 + x0 * 3;
				int i10 = row0 + x1 * 3;
				int i01 = row1 + x0 * 3;
				int i11 = row1 + x1 * 3;
				int o = dstRow + x * 3;

				for (int c = 0; c < 3; c++) {
					int top = ((src[i00 + c] & 0xFF) * invFx + (src[i10 + c] & 0xFF) * fxi) >> 8;
					int bot = ((src[i01 + c] & 0xFF) * invFx + (src[i11 + c] & 0xFF) * fxi) >> 8;
					dst[o + c] = (byte) ((top * invFy + bot * fyi) >> 8);
				}
			}
		}
		return dst;
	}

	static String findFfmpeg(String customPath) {
		if (customPath != null && !customPath.isBlank()) {
			File f = new File(customPath.trim());
			if (f.isFile() && f.canExecute()) {
				return f.getAbsolutePath();
			}
		}
		String[] candidates = {
				"ffmpeg",
				"/data/data/com.termux/files/usr/bin/ffmpeg",
				"/data/user/0/ai.antigem/files/usr/bin/ffmpeg",
				"/usr/bin/ffmpeg",
				"/usr/local/bin/ffmpeg",
				"/opt/homebrew/bin/ffmpeg"
		};
		for (String cand : candidates) {
			try {
				Process p = new ProcessBuilder(cand, "-version")
						.redirectErrorStream(true)
						.start();
				int code = p.waitFor();
				if (code == 0) {
					return cand;
				}
			} catch (Exception ignored) {
			}
		}
		return null;
	}

	static VideoEncoder create(Path outputFile, VideoRenderSettings settings) throws IOException {
		int w = settings.effectiveWidth();
		int h = settings.effectiveHeight();
		int fps = settings.fps;

		if (settings.encoderMode == VideoRenderSettings.EncoderMode.FFMPEG) {
			String ff = findFfmpeg(settings.customFfmpegPath);
			if (ff == null) {
				throw new IOException("FFmpeg executable not found. Switch Encoder to Auto or Built-in H.264.");
			}
			return new FfmpegEncoder(ff, outputFile, w, h, fps, settings.quality);
		}

		if (settings.encoderMode == VideoRenderSettings.EncoderMode.AUTO) {
			String ff = findFfmpeg(settings.customFfmpegPath);
			if (ff != null) {
				try {
					return new FfmpegEncoder(ff, outputFile, w, h, fps, settings.quality);
				} catch (IOException ignored) {
					// Fallback seamlessly to pure-Java H.264 encoder
				}
			}
		}

		return new JCodecEncoder(outputFile, w, h, fps, settings.quality);
	}
}
