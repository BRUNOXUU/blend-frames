package dev.blendframes;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * Camera reprojection (rotation only) for the generated frame.
 *
 * <p>Each frame keeps a copy of the world image taken right before the hand and HUD are drawn,
 * plus the camera rotation and projection. The in-between frame uses a camera rotated halfway
 * between the two real frames; per pixel we look up where that view direction landed in each
 * real frame, so turning the camera shows the scenery once, in the in-between position, instead
 * of as a double image. Camera movement, entities and particles are not reprojected and blend.
 *
 * <p>The hand is masked exactly by the hand depth pass; HUD and menus are taken from the newest
 * real frame by comparing it with the copy taken after the hand.
 */
final class Reprojection {
	static final int UBO_SIZE = new Std140SizeCalculator().putMat4f().putMat4f().putVec4().get();

	private static final TextureTarget[] worldSnapshots = new TextureTarget[2];
	private static int current;
	private static boolean currentSnapshotValid;
	private static boolean previousSnapshotValid;

	/** Current frame after the hand (before the GUI); its depth holds only the hand. */
	private static @Nullable TextureTarget sceneSnapshot;
	private static boolean sceneValid;
	private static boolean handDepthValid;

	private static final Matrix4f currentProj = new Matrix4f();
	private static final Matrix4f currentView = new Matrix4f();
	private static final Matrix4f previousProj = new Matrix4f();
	private static final Matrix4f previousView = new Matrix4f();
	private static boolean currentCameraValid;
	private static boolean previousCameraValid;


	private Reprojection() {}

	/** The level projection matrix of this frame (includes FOV, view bobbing, nausea). */
	static void onLevelProjection(Matrix4f projection) {
		CameraRenderState camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
		currentProj.set(projection);
		currentView.set(camera.viewRotationMatrix);
		currentCameraValid = !camera.isPanoramicMode;
	}

	/** Right before the hand and HUD are drawn: keep a copy of the world-only image. */
	static void snapshotWorld() {
		if (!BlendConfig.reprojection || !FrameBlender.isWarm() || FrameBlender.isBroken()
			|| dev.blendframes.compat.IrisCompat.shaderPackInUse()) return;
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (main.getColorTexture() == null) return;
		TextureTarget snapshot = snapshot(current, main.width, main.height);
		RenderSystem.getDevice().createCommandEncoder()
			.copyTextureToTexture(main.getColorTexture(), snapshot.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
		currentSnapshotValid = true;
	}

	/**
	 * After the hand, right before the GUI. The hand is drawn into a freshly cleared depth buffer,
	 * so here the depth buffer marks exactly the hand pixels (unless post effects are active, in
	 * which case the hand uses a separate depth buffer).
	 */
	static void snapshotScene(boolean handInMainDepth) {
		if (!currentSnapshotValid) return;
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (main.getColorTexture() == null || main.getDepthTexture() == null) return;
		if (sceneSnapshot == null) {
			sceneSnapshot = new TextureTarget("Blend Frames / Scene", main.width, main.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
		} else if (sceneSnapshot.width != main.width || sceneSnapshot.height != main.height) {
			sceneSnapshot.resize(main.width, main.height);
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.copyTextureToTexture(main.getColorTexture(), sceneSnapshot.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
		encoder.copyTextureToTexture(main.getDepthTexture(), sceneSnapshot.getDepthTexture(), 0, 0, 0, 0, 0, main.width, main.height);
		sceneValid = true;
		handDepthValid = handInMainDepth;
	}

	/** True when this frame and the previous one both have a world copy and camera data. */
	static boolean available() {
		return BlendConfig.reprojection && currentSnapshotValid && previousSnapshotValid && currentCameraValid && previousCameraValid
			// With an Iris shader pack the hand is part of the world copy; see IrisCompat.
			&& !dev.blendframes.compat.IrisCompat.shaderPackInUse();
	}

	static @Nullable TextureTarget previousWorld() {
		return worldSnapshots[current ^ 1];
	}

	static @Nullable TextureTarget currentWorld() {
		return worldSnapshots[current];
	}

	static @Nullable TextureTarget scene() {
		return sceneValid ? sceneSnapshot : null;
	}

	/** Fills the uniform buffer for the blend shader and returns it. */
	static GpuBufferSlice writeUniforms(boolean reproject) {
		Matrix4f prevFromMid = new Matrix4f();
		Matrix4f curFromMid = new Matrix4f();
		if (reproject) {
			// Camera rotated halfway between the two real frames.
			Quaternionf prevRot = previousView.getNormalizedRotation(new Quaternionf());
			Quaternionf curRot = currentView.getNormalizedRotation(new Quaternionf());
			Matrix4f midView = new Matrix4f().rotation(prevRot.slerp(curRot, 0.5f, new Quaternionf()));
			Matrix4f midViewProj = previousProj.lerp(currentProj, 0.5f, new Matrix4f()).mul(midView);

			Matrix3f midInverse = directionToScreen(midViewProj).invert();
			toMat4(directionToScreen(previousProj.mul(previousView, new Matrix4f())).mul(midInverse), prevFromMid);
			toMat4(directionToScreen(currentProj.mul(currentView, new Matrix4f())).mul(midInverse), curFromMid);
		}
		boolean scene = sceneValid;
		// Per-frame transient memory: unlike a fenced ring buffer it never waits for the GPU to
		// finish earlier frames, which caused 2-6 ms stalls when the GPU was the bottleneck.
		var device = RenderSystem.getDevice();
		long alignment = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		GpuBufferSlice slice;
		try (GpuBufferSlice.MappedView view = device.createCommandEncoder().transientMemory()
				.allocateGpuMapped(UBO_SIZE, alignment, GpuBuffer.USAGE_UNIFORM)) {
			Std140Builder.intoBuffer(view.data())
				.putMat4f(prevFromMid)
				.putMat4f(curFromMid)
				.putVec4(reproject ? 1f : 0f, scene ? 1f : 0f, scene && handDepthValid ? 1f : 0f, 0f);
			slice = view.slice();
		}
		return slice;
	}

	/** End of a real frame: this frame's data becomes "previous". */
	static void endFrame() {
		previousSnapshotValid = currentSnapshotValid;
		previousCameraValid = currentCameraValid;
		previousProj.set(currentProj);
		previousView.set(currentView);
		current ^= 1;
		currentSnapshotValid = false;
		currentCameraValid = false;
		sceneValid = false;
	}

	static void invalidate() {
		currentSnapshotValid = false;
		previousSnapshotValid = false;
	}

	/**
	 * For a view-projection matrix M, a view direction d (w = 0) lands on screen at
	 * ndc = (Md).xy / (Md).w, which is linear in d: rows x, y and w of M, columns 0..2.
	 */
	private static Matrix3f directionToScreen(Matrix4f m) {
		int[] rows = {0, 1, 3};
		Matrix3f k = new Matrix3f();
		for (int r = 0; r < 3; r++) {
			for (int c = 0; c < 3; c++) {
				k.set(c, r, m.get(c, rows[r]));
			}
		}
		return k;
	}

	private static void toMat4(Matrix3f m, Matrix4f dest) {
		dest.identity();
		for (int c = 0; c < 3; c++) {
			for (int r = 0; r < 3; r++) {
				dest.set(c, r, m.get(c, r));
			}
		}
	}

	private static TextureTarget snapshot(int index, int width, int height) {
		TextureTarget target = worldSnapshots[index];
		if (target == null) {
			target = new TextureTarget("Blend Frames / World " + index, width, height, GpuFormat.RGBA8_UNORM, null);
			worldSnapshots[index] = target;
			previousSnapshotValid = false;
		} else if (target.width != width || target.height != height) {
			for (TextureTarget t : worldSnapshots) {
				if (t != null) t.resize(width, height);
			}
			previousSnapshotValid = false;
		}
		return target;
	}
}
