package com.replayx.render;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class VideoRenderSettingsTest {
	@Test
	public void resolutionPresetsAndCustomClamping() {
		VideoRenderSettings s = new VideoRenderSettings();
		assertEquals(1280, s.effectiveWidth());
		assertEquals(720, s.effectiveHeight());

		s.resolution = VideoRenderSettings.Resolution.R_1080P;
		assertEquals(1920, s.effectiveWidth());
		assertEquals(1080, s.effectiveHeight());

		s.resolution = VideoRenderSettings.Resolution.R_1440P;
		assertEquals(2560, s.effectiveWidth());
		assertEquals(1440, s.effectiveHeight());

		s.resolution = VideoRenderSettings.Resolution.CUSTOM;
		s.customWidth = 1921; // H.264 requires even dimensions
		s.customHeight = 1079;
		assertEquals(1920, s.effectiveWidth());
		assertEquals(1078, s.effectiveHeight());

		s.customWidth = 100;
		s.customHeight = 99999;
		assertEquals(VideoRenderSettings.MIN_CUSTOM_DIM & ~1, s.effectiveWidth());
		assertEquals(VideoRenderSettings.MAX_CUSTOM_DIM & ~1, s.effectiveHeight());
	}

	@Test
	public void enumLabelsAndRotation() {
		assertEquals(VideoRenderSettings.Quality.HIGH, VideoRenderSettings.Quality.fromName("high"));
		assertEquals(VideoRenderSettings.Quality.ULTRA, VideoRenderSettings.Quality.fromName("Ultra"));
		assertEquals(VideoRenderSettings.EncoderMode.BUILTIN, VideoRenderSettings.EncoderMode.fromName("Built-in H.264"));
		assertEquals(VideoRenderSettings.Resolution.R_1080P, VideoRenderSettings.Resolution.fromLabel("1080p"));
		assertEquals(VideoRenderSettings.Quality.LOW, VideoRenderSettings.Quality.ULTRA.next());
		assertArrayEquals(new int[]{30, 60, 120}, VideoRenderSettings.FPS_OPTIONS);
		assertArrayEquals(new double[]{0.5, 1.0, 2.0, 4.0}, VideoRenderSettings.SPEED_OPTIONS, 0.0001);
	}

	@Test
	public void renderDistanceLimitsWithLowMemoryMode() {
		VideoRenderSettings s = new VideoRenderSettings();
		s.quality = VideoRenderSettings.Quality.ULTRA;
		s.renderDistance = 32;
		assertEquals(24, s.effectiveRenderDistance());

		s.lowMemoryMode = true;
		assertEquals(8, s.effectiveRenderDistance());

		s.lowMemoryMode = false;
		s.renderDistance = 4;
		assertEquals(4, s.effectiveRenderDistance());
	}

	@Test
	public void outputDirectoryResolutionAndHumanReadableBytes() throws Exception {
		Path gameDir = Files.createTempDirectory("replayx-settings");
		try {
			assertEquals(gameDir.resolve("replayx/renders"), VideoRenderSettings.resolveOutputDirectory(gameDir, ""));
			assertTrue(Files.isDirectory(gameDir.resolve("replayx/renders")));

			Path custom = VideoRenderSettings.resolveOutputDirectory(gameDir, "my_exports");
			assertEquals(gameDir.resolve("my_exports"), custom);
			assertTrue(Files.isDirectory(custom));

			Path abs = Files.createTempDirectory("replayx-abs-out");
			try {
				assertEquals(abs, VideoRenderSettings.resolveOutputDirectory(gameDir, abs.toString()));
			} finally {
				Files.deleteIfExists(abs);
			}

			assertEquals("0 MB", VideoRenderSettings.formatBytes(0));
			assertEquals("1 MB", VideoRenderSettings.formatBytes(1024L * 1024L));
			assertEquals("1.5 GB", VideoRenderSettings.formatBytes(1536L * 1024L * 1024L));
			assertNotNull(VideoRenderSettings.formatUsableSpace(gameDir));
		} finally {
			assertTrue(com.replayx.TestFiles.deleteTree(gameDir));
		}
	}
}
