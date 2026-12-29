package com.replayx.replay;

import com.replayx.recording.FrameSnapshot;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class CameraPathTest {
	@Test
	public void addOrReplaceSortsAndRemoves() {
		CameraPath path = new CameraPath();
		path.addOrReplace(new CameraPath.Keyframe(100, 10, 20, 30, 0, 0, 70));
		path.addOrReplace(new CameraPath.Keyframe(0, 0, 0, 0, 0, 0, 70));
		path.addOrReplace(new CameraPath.Keyframe(100.2, 99, 99, 99, 0, 0, 70)); // within 0.5 of 100
		assertEquals(2, path.keyframes.size());
		assertEquals(0.0, path.keyframes.get(0).tick, 0.001);
		assertEquals(100.2, path.keyframes.get(1).tick, 0.001);
		path.removeAt(0);
		assertEquals(1, path.keyframes.size());
		path.clear();
		assertFalse(path.hasPath());
	}

	@Test
	public void linearInterpolationAndShortestAngleYawWrap() {
		CameraPath path = new CameraPath();
		path.smoothSpline = false;
		path.enabled = true;
		path.addOrReplace(new CameraPath.Keyframe(0, 0, 10, 0, 170, -10, 60));
		path.addOrReplace(new CameraPath.Keyframe(100, 100, 20, -40, -170, 10, 80));

		CameraPath.Pose mid = path.evaluate(50);
		assertEquals(50, mid.x, 0.001);
		assertEquals(15, mid.y, 0.001);
		assertEquals(-20, mid.z, 0.001);
		assertEquals(0, mid.pitch, 0.001);
		assertEquals(70, mid.fov, 0.001);
		// Shortest path from 170 to -170 is +20 degrees => 180 at t=0.5 (not 0)
		assertEquals(180, mid.yaw, 0.01);
	}

	@Test
	public void catmullRomSplineIsContinuousAtKeyframes() {
		CameraPath path = new CameraPath();
		path.smoothSpline = true;
		path.enabled = true;
		for (int i = 0; i <= 4; i++) {
			path.addOrReplace(new CameraPath.Keyframe(i * 20, i * 5.0, 10 + i, Math.sin(i), i * 30.0f, -15, 70));
		}
		CameraPath.Pose atKey = path.evaluate(40);
		assertEquals(10.0, atKey.x, 0.001);
		assertEquals(12.0, atKey.y, 0.001);
		assertEquals(60.0, atKey.yaw, 0.01);
		assertEquals(70.0, atKey.fov, 0.01);
	}

	@Test
	public void allPresetsGenerateUsableKeyframes() {
		CameraPath orbit = new CameraPath();
		orbit.applyOrbitPreset(10, 64, -20, 12, 5, 200);
		assertTrue(orbit.hasPath());
		assertEquals(9, orbit.keyframes.size());
		assertEquals(0.0, orbit.keyframes.get(0).tick, 0.001);
		assertEquals(200.0, orbit.keyframes.get(8).tick, 0.001);
		assertEquals(orbit.keyframes.get(0).x, orbit.keyframes.get(8).x, 0.001);
		assertEquals(orbit.keyframes.get(0).z, orbit.keyframes.get(8).z, 0.001);

		CameraPath flyby = new CameraPath();
		flyby.applyFlybyPreset(0, 64, 0, 0, 120);
		assertTrue(flyby.hasPath());
		assertEquals(4, flyby.keyframes.size());
		assertNotNull(flyby.evaluate(60));

		CameraPath topDown = new CameraPath();
		topDown.applyTopDownPreset(0, 64, 0, 20, 40, 100);
		assertTrue(topDown.hasPath());
		assertEquals(3, topDown.keyframes.size());
		assertTrue(topDown.evaluate(50).pitch > 60);
	}

	@Test
	public void chasePresetFollowsRecordedPlayerTrajectory() {
		List<FrameSnapshot> frames = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			frames.add(new FrameSnapshot(i * 5, i * 0.5, 64, i * 0.25, 0, 0, 0, (byte) 1, "", "",
					Collections.emptyList(), Collections.emptyList()));
		}
		CameraPath chase = new CameraPath();
		chase.applyChasePreset(frames, 6, 3);
		assertTrue(chase.hasPath());
		assertTrue(chase.keyframes.size() >= 2);
		assertEquals(0.0, chase.keyframes.get(0).tick, 0.001);
		assertEquals(195.0, chase.keyframes.get(chase.keyframes.size() - 1).tick, 0.001);
		// Camera must be behind the player (negative Z when facing +Z) and look slightly down
		assertTrue(chase.keyframes.get(0).z < 0);
		assertTrue(chase.keyframes.get(0).pitch > 0);
	}

	@Test
	public void jsonRoundTripPreservesPath() throws Exception {
		Path dir = Files.createTempDirectory("replayx-camerapath");
		try {
			CameraPath path = new CameraPath();
			path.applyOrbitPreset(1, 2, 3, 10, 4, 80);
			path.addOrReplace(new CameraPath.Keyframe(40, 7, 8, 9, 123.5f, -20, 65));
			path.save(dir);
			assertTrue(Files.exists(dir.resolve("camera_path.json")));

			CameraPath loaded = CameraPath.load(dir);
			assertTrue(loaded.hasPath());
			assertTrue(loaded.smoothSpline);
			assertEquals(path.keyframes.size(), loaded.keyframes.size());
			CameraPath.Pose a = path.evaluate(37.5);
			CameraPath.Pose b = loaded.evaluate(37.5);
			assertEquals(a.x, b.x, 0.001);
			assertEquals(a.yaw, b.yaw, 0.001);
			assertEquals(a.fov, b.fov, 0.001);
		} finally {
			com.replayx.TestFiles.deleteTree(dir);
		}
	}
}
