package dev.blendframes.test;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Moves the camera at constant speed, updated every real frame, so motion is perfectly smooth in
 * time. (Test input arrives once per game tick, which would make per-frame motion uneven.)
 * Either turns (yaw + gentle nod) or walks sideways at a fixed view direction.
 */
public final class CameraSpin {
	public static volatile boolean active;
	private static volatile boolean walking;
	private static float degreesPerSecond;
	private static double blocksPerSecond;
	private static long startNs;
	private static float startYaw;
	private static Vec3 startPos = Vec3.ZERO;
	private static Vec3 walkDirection = Vec3.ZERO;

	private CameraSpin() {}

	public static void start(Minecraft mc, float degPerSec) {
		degreesPerSecond = degPerSec;
		walking = false;
		startNs = System.nanoTime();
		startYaw = mc.player.getYRot();
		active = true;
	}

	/** Walk sideways (strafe right) while looking at `yaw`. */
	public static void startWalk(Minecraft mc, float yaw, double speed) {
		blocksPerSecond = speed;
		walking = true;
		startYaw = yaw;
		startPos = mc.player.position();
		double rad = Math.toRadians(yaw);
		// Minecraft: yaw 0 looks toward +Z; "right" of that view is -X.
		walkDirection = new Vec3(-Math.cos(rad), 0, -Math.sin(rad));
		movePitch = 15f;
		startNs = System.nanoTime();
		active = true;
	}

	private static float movePitch = 15f;
	/** Average pitch while turning (positive looks down). */
	public static float basePitch = 10f;

	/** Fly with a constant velocity (blocks/second) while looking at yaw/pitch. */
	public static void startFly(Minecraft mc, float yaw, float pitch, Vec3 velocity) {
		blocksPerSecond = 1.0;
		walking = true;
		startYaw = yaw;
		movePitch = pitch;
		startPos = mc.player.position();
		walkDirection = velocity;
		startNs = System.nanoTime();
		active = true;
	}

	public static void stop() {
		active = false;
		walking = false;
	}

	/** Called at the start of every rendered frame. */
	public static void apply(Minecraft mc) {
		if (!active || mc.player == null) return;
		float t = (System.nanoTime() - startNs) / 1e9f;
		if (walking) {
			Vec3 p = startPos.add(walkDirection.scale(blocksPerSecond * t));
			mc.player.setPos(p.x, p.y, p.z);
			mc.player.xo = p.x;
			mc.player.yo = p.y;
			mc.player.zo = p.z;
			mc.player.xOld = p.x;
			mc.player.yOld = p.y;
			mc.player.zOld = p.z;
			mc.player.setDeltaMovement(Vec3.ZERO);
			mc.player.setYRot(startYaw);
			mc.player.yRotO = startYaw;
			mc.player.setXRot(movePitch);
			mc.player.xRotO = movePitch;
			return;
		}
		float yaw = startYaw + degreesPerSecond * t;
		// Also nod up and down so both screen axes are exercised.
		float pitch = basePitch + 12f * (float) Math.sin(t * 2.0);
		mc.player.setYRot(yaw);
		mc.player.yRotO = yaw;
		mc.player.setXRot(pitch);
		mc.player.xRotO = pitch;
	}
}
