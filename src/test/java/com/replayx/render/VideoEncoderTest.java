package com.replayx.render;

import org.junit.Test;

import static org.junit.Assert.*;

public class VideoEncoderTest {
	@Test
	public void scaleSameSizeReturnsOriginalArray() {
		byte[] src = new byte[]{1, 2, 3, 4, 5, 6};
		assertSame(src, VideoEncoder.scaleRgb24(src, 1, 2, 1, 2));
	}

	@Test
	public void scaleDownAveragesUniformColor() {
		int sw = 8, sh = 8;
		byte[] src = new byte[sw * sh * 3];
		for (int i = 0; i < src.length; i += 3) {
			src[i] = (byte) 40;
			src[i + 1] = (byte) 120;
			src[i + 2] = (byte) 200;
		}
		byte[] dst = VideoEncoder.scaleRgb24(src, sw, sh, 4, 4);
		assertEquals(4 * 4 * 3, dst.length);
		for (int i = 0; i < dst.length; i += 3) {
			assertEquals(40, dst[i] & 0xFF);
			assertEquals(120, dst[i + 1] & 0xFF);
			assertEquals(200, dst[i + 2] & 0xFF);
		}
	}

	@Test
	public void scaleUpPreservesCornerColors() {
		byte[] src = new byte[]{
				10, 20, 30, (byte) 200, (byte) 210, (byte) 220,
				50, 60, 70, (byte) 240, (byte) 250, (byte) 255
		};
		byte[] dst = VideoEncoder.scaleRgb24(src, 2, 2, 4, 4);
		assertEquals(4 * 4 * 3, dst.length);
		assertEquals(10, dst[0] & 0xFF);
		assertEquals(30, dst[2] & 0xFF);
		assertEquals(200, dst[3 * 3] & 0xFF);
		assertEquals(240, dst[(3 * 4 + 3) * 3] & 0xFF);
		// Center pixel is a bilinear blend of all four corners
		int c = (1 * 4 + 1) * 3;
		int r = dst[c] & 0xFF, g = dst[c + 1] & 0xFF, b = dst[c + 2] & 0xFF;
		assertTrue(r > 10 && r < 240);
		assertTrue(g > 20 && g < 250);
		assertTrue(b > 30 && b < 255);
	}
}
