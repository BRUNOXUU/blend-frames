package dev.blendframes;

import org.joml.Matrix4f;

/** Public entry points for the mixins (Reprojection itself stays package-private). */
public final class ReprojectionHooks {
	private ReprojectionHooks() {}

	public static void onLevelProjection(Matrix4f projection) {
		Reprojection.onLevelProjection(projection);
	}

	public static void snapshotWorld() {
		Reprojection.snapshotWorld();
	}

	public static void snapshotScene(boolean handInMainDepth) {
		Reprojection.snapshotScene(handInMainDepth);
	}
}
