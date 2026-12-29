package com.replayx.render;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Streams raw RGB24 frames directly into FFmpeg (libx264, yuv420p, faststart MP4).
 * Zero intermediate frame files written to disk — optimal for PojavLauncher and low-end storage!
 */
public final class FfmpegEncoder implements VideoEncoder {
	private final Process process;
	private final OutputStream stdin;
	private final int width;
	private final int height;
	private boolean closed = false;

	public FfmpegEncoder(String ffmpegBin, Path outputFile, int width, int height, int fps, VideoRenderSettings.Quality quality) throws IOException {
		this.width = width;
		this.height = height;
		if (outputFile.getParent() != null) {
			Files.createDirectories(outputFile.getParent());
		}
		ProcessBuilder pb = new ProcessBuilder(
				ffmpegBin,
				"-y",
				"-f", "rawvideo",
				"-pix_fmt", "rgb24",
				"-s", width + "x" + height,
				"-r", String.valueOf(fps),
				"-i", "-",
				"-c:v", "libx264",
				"-preset", quality.ffmpegPreset,
				"-crf", String.valueOf(quality.ffmpegCrf),
				"-pix_fmt", "yuv420p",
				"-movflags", "+faststart",
				outputFile.toAbsolutePath().toString()
		);
		pb.redirectErrorStream(true);
		pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
		this.process = pb.start();
		this.stdin = new BufferedOutputStream(process.getOutputStream(), 1024 * 1024);
	}

	@Override
	public String getName() {
		return "FFmpeg (libx264 MP4)";
	}

	@Override
	public void writeFrameRgb(byte[] rgb24, int w, int h) throws IOException {
		if (closed) throw new IOException("Encoder already closed");
		byte[] frame = (w == width && h == height) ? rgb24 : VideoEncoder.scaleRgb24(rgb24, w, h, width, height);
		stdin.write(frame);
	}

	@Override
	public void close() throws IOException {
		if (closed) return;
		closed = true;
		try {
			stdin.flush();
			stdin.close();
		} catch (IOException ignored) {
		}
		try {
			int code = process.waitFor();
			if (code != 0) {
				throw new IOException("FFmpeg exited with code " + code);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			process.destroyForcibly();
			throw new IOException("Interrupted waiting for FFmpeg", e);
		}
	}
}
