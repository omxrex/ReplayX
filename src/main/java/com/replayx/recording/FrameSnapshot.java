package com.replayx.recording;

import java.util.List;

/**
 * Pure data snapshot of one recorded gameplay tick (strictly player perspective + world deltas).
 */
public final class FrameSnapshot {
	public final int tick;
	public final double px;
	public final double py;
	public final double pz;
	public final float yaw;
	public final float pitch;
	public final float headYaw;
	public final byte flags; // bit0=onGround, bit1=sneaking, bit2=sprinting, bit3=swimming
	public final String mainHandItem;
	public final String offHandItem;
	public final List<BlockChange> blockChanges;
	public final List<EntitySnapshot> entities;

	public FrameSnapshot(
			int tick,
			double px,
			double py,
			double pz,
			float yaw,
			float pitch,
			float headYaw,
			byte flags,
			String mainHandItem,
			String offHandItem,
			List<BlockChange> blockChanges,
			List<EntitySnapshot> entities
	) {
		this.tick = tick;
		this.px = px;
		this.py = py;
		this.pz = pz;
		this.yaw = yaw;
		this.pitch = pitch;
		this.headYaw = headYaw;
		this.flags = flags;
		this.mainHandItem = mainHandItem != null ? mainHandItem : "";
		this.offHandItem = offHandItem != null ? offHandItem : "";
		this.blockChanges = blockChanges;
		this.entities = entities;
	}

	public static final class BlockChange {
		public final int x;
		public final int y;
		public final int z;
		public final String blockState;

		public BlockChange(int x, int y, int z, String blockState) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.blockState = blockState;
		}
	}

	public static final class EntitySnapshot {
		public final int id;
		public final String typeId;
		public final double x;
		public final double y;
		public final double z;
		public final float yaw;
		public final float pitch;
		public final byte flags; // bit0=onGround, bit1=sneaking, bit2=sprinting

		public EntitySnapshot(int id, String typeId, double x, double y, double z, float yaw, float pitch, byte flags) {
			this.id = id;
			this.typeId = typeId;
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.pitch = pitch;
			this.flags = flags;
		}
	}
}
