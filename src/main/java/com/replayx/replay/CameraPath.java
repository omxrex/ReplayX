package com.replayx.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Smooth cinematic camera path editor & evaluator (per-replay JSON storage).
 * Supports Catmull-Rom spline interpolation, Linear interpolation, shortest-angle yaw wrapping,
 * FOV transitions, and one-click orbit / flyby presets.
 */
public final class CameraPath {
	private static final Logger LOGGER = LoggerFactory.getLogger("replayx");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "camera_path.json";

	public boolean enabled = false;
	public boolean smoothSpline = true; // true = Catmull-Rom, false = Linear
	public List<Keyframe> keyframes = new ArrayList<>();

	public static final class Keyframe {
		public double tick;
		public double x;
		public double y;
		public double z;
		public float yaw;
		public float pitch;
		public float fov = 70.0f;

		public Keyframe() {
		}

		public Keyframe(double tick, double x, double y, double z, float yaw, float pitch, float fov) {
			this.tick = tick;
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.pitch = pitch;
			this.fov = fov;
		}
	}

	public static final class Pose {
		public final double x;
		public final double y;
		public final double z;
		public final float yaw;
		public final float pitch;
		public final float fov;

		public Pose(double x, double y, double z, float yaw, float pitch, float fov) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.pitch = pitch;
			this.fov = fov;
		}
	}

	public void addOrReplace(Keyframe kf) {
		keyframes.removeIf(existing -> Math.abs(existing.tick - kf.tick) < 0.5);
		keyframes.add(kf);
		sort();
	}

	public void removeAt(int index) {
		if (index >= 0 && index < keyframes.size()) {
			keyframes.remove(index);
		}
	}

	public void clear() {
		keyframes.clear();
		enabled = false;
	}

	public void sort() {
		keyframes.sort(Comparator.comparingDouble(k -> k.tick));
	}

	public boolean hasPath() {
		return enabled && !keyframes.isEmpty();
	}

	/**
	 * Generates a smooth 360-degree cinematic orbit preset around the given center point.
	 */
	public void applyOrbitPreset(double cx, double cy, double cz, double radius, double heightOffset, int totalTicks) {
		keyframes.clear();
		int duration = Math.max(40, totalTicks);
		int count = 8;
		for (int i = 0; i <= count; i++) {
			double frac = i / (double) count;
			double angle = frac * Math.PI * 2.0;
			double x = cx + Math.cos(angle) * radius;
			double z = cz + Math.sin(angle) * radius;
			double y = cy + heightOffset;
			double dx = cx - x;
			double dy = (cy + 1.5) - y;
			double dz = cz - z;
			double horiz = Math.hypot(dx, dz);
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
			float pitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));
			keyframes.add(new Keyframe(frac * duration, x, y, z, yaw, pitch, 70.0f));
		}
		this.smoothSpline = true;
		this.enabled = true;
	}

	/**
	 * Generates a smooth sweeping cinematic flyby preset from behind the start viewpoint forward.
	 */
	public void applyFlybyPreset(double cx, double cy, double cz, float baseYaw, int totalTicks) {
		keyframes.clear();
		int duration = Math.max(40, totalTicks);
		double rad = Math.toRadians(baseYaw);
		double fx = -Math.sin(rad);
		double fz = Math.cos(rad);
		double rx = Math.cos(rad);
		double rz = Math.sin(rad);

		double[][] offsets = {
				{-12, 8, -10},
				{-4, 5, -3},
				{6, 4, 4},
				{16, 7, 10}
		};
		for (int i = 0; i < offsets.length; i++) {
			double frac = i / (double) (offsets.length - 1);
			double x = cx + fx * offsets[i][0] + rx * offsets[i][2];
			double y = cy + offsets[i][1];
			double z = cz + fz * offsets[i][0] + rz * offsets[i][2];
			double dx = (cx + fx * 6.0) - x;
			double dy = (cy + 1.2) - y;
			double dz = (cz + fz * 6.0) - z;
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
			float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
			keyframes.add(new Keyframe(frac * duration, x, y, z, yaw, pitch, 65.0f + (float) (frac * 10.0)));
		}
		this.smoothSpline = true;
		this.enabled = true;
	}

	/**
	 * Cinematic top-down / bird's-eye angle with a gentle descent and yaw sweep.
	 */
	public void applyTopDownPreset(double cx, double cy, double cz, double radius, double height, int totalTicks) {
		keyframes.clear();
		int duration = Math.max(40, totalTicks);
		float yaw = (float) Math.toDegrees(Math.atan2(-(cx - (cx + 1.0)), (cz - (cz + radius))));
		keyframes.add(new Keyframe(0, cx + radius, cy + height, cz, yaw, 68.0f, 70.0f));
		keyframes.add(new Keyframe(duration * 0.5, cx, cy + height * 0.85, cz + radius * 0.35, yaw - 35.0f, 75.0f, 70.0f));
		keyframes.add(new Keyframe(duration, cx - radius, cy + height, cz, yaw - 70.0f, 68.0f, 70.0f));
		this.smoothSpline = true;
		this.enabled = true;
	}

	/**
	 * Smooth third-person chase camera that follows the actual recorded player trajectory.
	 * Positions the camera behind and above the player and aims toward where they are heading.
	 */
	public void applyChasePreset(List<com.replayx.recording.FrameSnapshot> frames, double backDistance, double height) {
		keyframes.clear();
		if (frames == null || frames.isEmpty()) return;
		int step = Math.max(10, frames.size() / 14);
		for (int i = 0; i < frames.size(); i += step) {
			com.replayx.recording.FrameSnapshot f = frames.get(i);
			double rad = Math.toRadians(f.yaw);
			double fx = -Math.sin(rad);
			double fz = Math.cos(rad);
			double x = f.px - fx * backDistance;
			double y = f.py + height;
			double z = f.pz - fz * backDistance;
			double targetX = f.px + fx * 4.0;
			double targetY = f.py + 1.4;
			double targetZ = f.pz + fz * 4.0;
			double dx = targetX - x;
			double dy = targetY - y;
			double dz = targetZ - z;
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
			float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
			keyframes.add(new Keyframe(f.tick, x, y, z, yaw, Math.max(-85.0f, Math.min(85.0f, pitch)), 70.0f));
		}
		com.replayx.recording.FrameSnapshot last = frames.get(frames.size() - 1);
		if (keyframes.isEmpty() || Math.abs(keyframes.get(keyframes.size() - 1).tick - last.tick) > 0.5) {
			com.replayx.recording.FrameSnapshot f = last;
			double rad = Math.toRadians(f.yaw);
			double fx = -Math.sin(rad);
			double fz = Math.cos(rad);
			double x = f.px - fx * backDistance;
			double y = f.py + height;
			double z = f.pz - fz * backDistance;
			double dx = (f.px + fx * 4.0) - x;
			double dy = (f.py + 1.4) - y;
			double dz = (f.pz + fz * 4.0) - z;
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
			float pitch = (float) Math.max(-85.0, Math.min(85.0, -Math.atan2(dy, Math.hypot(dx, dz))));
			keyframes.add(new Keyframe(f.tick, x, y, z, yaw, pitch, 70.0f));
		}
		this.smoothSpline = true;
		this.enabled = true;
	}

	public Pose evaluate(double tick) {
		if (keyframes.isEmpty()) return null;
		sort();
		int n = keyframes.size();
		if (n == 1 || tick <= keyframes.get(0).tick) {
			Keyframe k = keyframes.get(0);
			return new Pose(k.x, k.y, k.z, k.yaw, k.pitch, k.fov);
		}
		if (tick >= keyframes.get(n - 1).tick) {
			Keyframe k = keyframes.get(n - 1);
			return new Pose(k.x, k.y, k.z, k.yaw, k.pitch, k.fov);
		}

		// Find segment [i1, i2]
		int i1 = 0;
		for (int i = 0; i < n - 1; i++) {
			if (tick >= keyframes.get(i).tick && tick <= keyframes.get(i + 1).tick) {
				i1 = i;
				break;
			}
		}
		int i2 = i1 + 1;
		Keyframe k1 = keyframes.get(i1);
		Keyframe k2 = keyframes.get(i2);
		double span = Math.max(0.0001, k2.tick - k1.tick);
		double t = (tick - k1.tick) / span;

		if (!smoothSpline || n < 3) {
			float yaw = lerpAngle(k1.yaw, k2.yaw, (float) t);
			return new Pose(
					lerp(k1.x, k2.x, t),
					lerp(k1.y, k2.y, t),
					lerp(k1.z, k2.z, t),
					yaw,
					(float) lerp(k1.pitch, k2.pitch, t),
					(float) lerp(k1.fov, k2.fov, t)
			);
		}

		Keyframe k0 = keyframes.get(Math.max(0, i1 - 1));
		Keyframe k3 = keyframes.get(Math.min(n - 1, i2 + 1));

		double x = catmullRom(k0.x, k1.x, k2.x, k3.x, t);
		double y = catmullRom(k0.y, k1.y, k2.y, k3.y, t);
		double z = catmullRom(k0.z, k1.z, k2.z, k3.z, t);

		// Unwrap yaw angles continuously so camera never spins 360 degrees across -180/+180
		double y0 = k0.yaw;
		double y1 = unwrap(y0, k1.yaw);
		double y2 = unwrap(y1, k2.yaw);
		double y3 = unwrap(y2, k3.yaw);
		float yaw = (float) catmullRom(y0, y1, y2, y3, t);
		float pitch = (float) Math.max(-90.0, Math.min(90.0, catmullRom(k0.pitch, k1.pitch, k2.pitch, k3.pitch, t)));
		float fov = (float) Math.max(30.0, Math.min(115.0, catmullRom(k0.fov, k1.fov, k2.fov, k3.fov, t)));

		return new Pose(x, y, z, yaw, pitch, fov);
	}

	public static CameraPath load(Path replayDir) {
		Path path = replayDir.resolve(FILE_NAME);
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				CameraPath cp = GSON.fromJson(reader, CameraPath.class);
				if (cp != null) {
					if (cp.keyframes == null) cp.keyframes = new ArrayList<>();
					cp.sort();
					return cp;
				}
			} catch (Exception e) {
				LOGGER.warn("Failed to load camera_path.json from {}", replayDir, e);
			}
		}
		return new CameraPath();
	}

	public void save(Path replayDir) {
		sort();
		try {
			Files.createDirectories(replayDir);
			try (Writer writer = Files.newBufferedWriter(replayDir.resolve(FILE_NAME))) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			LOGGER.error("Failed to save camera_path.json to {}", replayDir, e);
		}
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	private static float lerpAngle(float a, float b, float t) {
		float delta = ((b - a + 540.0f) % 360.0f) - 180.0f;
		return a + delta * t;
	}

	private static double unwrap(double ref, double angle) {
		double d = ((angle - ref + 540.0) % 360.0) - 180.0;
		return ref + d;
	}

	private static double catmullRom(double p0, double p1, double p2, double p3, double t) {
		double t2 = t * t;
		double t3 = t2 * t;
		return 0.5 * ((2.0 * p1)
				+ (-p0 + p2) * t
				+ (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
				+ (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3);
	}
}
