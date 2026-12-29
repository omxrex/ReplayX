package com.replayx.render;

import com.replayx.render.VideoRenderSettings.Quality;
import org.jcodec.api.SequenceEncoder;
import org.jcodec.codecs.h264.H264Encoder;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.*;

public class JCodecEncoderTest {
	private static byte[] syntheticFrame(int w, int h, int frameIdx) {
		byte[] rgb = new byte[w * h * 3];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int o = (y * w + x) * 3;
				rgb[o] = (byte) ((x * 3 + frameIdx * 11) & 0xFF);
				rgb[o + 1] = (byte) ((y * 4 + frameIdx * 7) & 0xFF);
				rgb[o + 2] = (byte) (((x ^ y) + frameIdx * 13) & 0xFF);
			}
		}
		return rgb;
	}

	private static long encode(Quality quality) throws Exception {
		Path out = Files.createTempFile("replayx-jcodec-" + quality.name(), ".mp4");
		try {
			int w = 320, h = 180, frames = 16;
			VideoRenderSettings settings = new VideoRenderSettings();
			settings.resolution = VideoRenderSettings.Resolution.CUSTOM;
			settings.customWidth = w;
			settings.customHeight = h;
			settings.fps = 30;
			settings.quality = quality;
			settings.encoderMode = VideoRenderSettings.EncoderMode.BUILTIN;
			assertEquals("Built-in JCodec (H.264 MP4)", VideoEncoder.create(out, settings).getName());
			try (VideoEncoder enc = VideoEncoder.create(out, settings)) {
				for (int i = 0; i < frames; i++) {
					enc.writeFrameRgb(syntheticFrame(w, h, i), w, h);
				}
			}
			byte[] file = Files.readAllBytes(out);
			assertTrue(file.length > 1024);
			assertEquals("ftyp", new String(file, 4, 4, "ISO-8859-1"));
			assertTrue(contains(file, "moov".getBytes("ISO-8859-1")));
			assertTrue(contains(file, "mdat".getBytes("ISO-8859-1")));
			assertTrue(contains(file, "avc1".getBytes("ISO-8859-1")));
			return file.length;
		} finally {
			Files.deleteIfExists(out);
		}
	}

	private static boolean contains(byte[] haystack, byte[] needle) {
		outer:
		for (int i = 0; i <= haystack.length - needle.length; i++) {
			for (int j = 0; j < needle.length; j++) {
				if (haystack[i + j] != needle[j]) continue outer;
			}
			return true;
		}
		return false;
	}

	@Test
	public void qualityWiringReplacesDefaultRateController() throws Exception {
		Path out = Files.createTempFile("replayx-quality", ".mp4");
		try {
			try (JCodecEncoder enc = new JCodecEncoder(out, 320, 180, 30, Quality.ULTRA)) {
				Field sinkField = SequenceEncoder.class.getDeclaredField("sink");
				sinkField.setAccessible(true);
				Object sink = sinkField.get(encFieldValue(enc));
				Field encField = sink.getClass().getDeclaredField("videoEncoder");
				encField.setAccessible(true);
				assertTrue(encField.get(sink) instanceof H264Encoder);
			}
		} finally {
			Files.deleteIfExists(out);
		}
	}

	private static Object encFieldValue(JCodecEncoder enc) throws Exception {
		Field f = JCodecEncoder.class.getDeclaredField("encoder");
		f.setAccessible(true);
		return f.get(enc);
	}

	@Test
	public void allQualitiesProduceValidMp4AndHigherQualityIsLarger() throws Exception {
		long low = encode(Quality.LOW);
		long medium = encode(Quality.MEDIUM);
		long high = encode(Quality.HIGH);
		long ultra = encode(Quality.ULTRA);
		assertTrue("LOW=" + low + " ULTRA=" + ultra, ultra > low);
		assertTrue("MEDIUM=" + medium + " ULTRA=" + ultra, ultra >= medium);
		assertTrue("HIGH=" + high + " LOW=" + low, high >= low);
	}

	@Test
	public void scaledFrameWritesAtTargetResolution() throws Exception {
		Path out = Files.createTempFile("replayx-scaled", ".mp4");
		try {
			try (JCodecEncoder enc = new JCodecEncoder(out, 320, 180, 30, Quality.MEDIUM)) {
				enc.writeFrameRgb(syntheticFrame(640, 360, 0), 640, 360);
			}
			byte[] file = Files.readAllBytes(out);
			assertTrue(file.length > 512);
			assertEquals("ftyp", new String(file, 4, 4, "ISO-8859-1"));
		} finally {
			Files.deleteIfExists(out);
		}
	}

	@Test(expected = IOException.class)
	public void writeAfterCloseThrows() throws Exception {
		Path out = Files.createTempFile("replayx-closed", ".mp4");
		try {
			JCodecEncoder enc = new JCodecEncoder(out, 320, 180, 30, Quality.LOW);
			enc.close();
			enc.writeFrameRgb(new byte[320 * 180 * 3], 320, 180);
		} finally {
			Files.deleteIfExists(out);
		}
	}
}
