package dev.blendframes;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.OptionalInt;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Frame blending: once real frame B is rendered, an in-between frame C = mix(A, B) is
 * presented first, and B itself is presented partway through rendering the next frame.
 * Display order: A, C, B, C', B', ...
 *
 * <p>Minecraft 1.21.11 version (OpenGL): frames reach the screen with presentTexture() and a
 * buffer swap, instead of 26.x's GpuSurface. 1.21.9 / 1.21.10: textures carry their own filtering
 * (the world copies are set to linear in Reprojection), so passes bind views without samplers.
 * 1.21.6 - 1.21.8 have no core/screenquad: the pass uses vanilla's blit_screen quad instead.
 * 1.21.5 has no texture views or uniform buffers: passes bind textures and set plain uniforms.
 */
public final class FrameBlender {
	public static final RenderPipeline PIPELINE = RenderPipeline.builder()
		.withLocation(Identifier.fromNamespaceAndPath("blendframes", "pipeline/frame_blend"))
		.withVertexShader("core/blit_screen")
		.withFragmentShader(Identifier.fromNamespaceAndPath("blendframes", "core/frame_blend"))
		.withUniform("PrevFromMid", UniformType.MATRIX4X4)
		.withUniform("CurFromMid", UniformType.MATRIX4X4)
		.withUniform("Params", UniformType.VEC4)
		.withSampler("PrevFinal")
		.withSampler("CurFinal")
		.withSampler("PrevWorld")
		.withSampler("CurWorld")
		.withSampler("CurScene")
		.withSampler("HandDepth")
		.withoutBlend()
		.withDepthWrite(false)
		.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
		.withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS)
		.build();

	private static @Nullable TextureTarget prevFrame;
	private static @Nullable TextureTarget blendFrame;
	private static boolean prevValid;
	private static boolean pendingPresent;
	private static boolean alternate;
	/** Present calls that block longer than this (VSync off) mean the GPU is saturated. */
	private static final long SATURATION_BLOCK_NS = 1_500_000L;
	private static final long DEGRADE_MIN_NS = 2_000_000_000L;
	private static final long DEGRADE_MAX_NS = 16_000_000_000L;
	/** While the GPU is saturated, 2x falls back to the 1.5x rhythm until this time. */
	private static long degradedUntilNs;
	private static long degradeWindowNs = DEGRADE_MIN_NS;
	/** Generated frames skipped because the GPU was saturated (for diagnostics and tests). */
	public static long gpuSaturationSkips;
	private static boolean lastFrameBlended;
	/** Whether the last generated frame used camera reprojection (for diagnostics and tests). */
	public static volatile boolean lastFrameReprojected;
	/** Test hook: receives (blended frame, real frame) each time a blended frame is inserted. Null in normal play. */
	public static java.util.function.@Nullable BiConsumer<RenderTarget, RenderTarget> captureHook;
	private static boolean broken;
	/** Counters for diagnostics and the automated client test. */
	public static long blendedFramesShown;
	public static long heldFramesShown;
	public static long realFrames;
	/** Frames per second over the last full second, for the HUD. */
	public static volatile int generatedPerSecond;
	public static volatile int realPerSecond;
	private static int generatedThisSecond;
	private static int realThisSecond;
	private static long secondStart;

	private static final FramePacer PACER = new FramePacer();
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes");

	private FrameBlender() {}

	public static boolean isBroken() {
		return broken;
	}

	/** Frames are being generated right now (mode on, and the auto mode, if enabled, says so). */
	public static boolean isActive() {
		return BlendConfig.mode != BlendMode.OFF && (!BlendConfig.auto || AutoMode.active());
	}

	/** Generating, or close enough to switching on that the previous-frame copies are kept fresh. */
	public static boolean isWarm() {
		return BlendConfig.mode != BlendMode.OFF && (!BlendConfig.auto || AutoMode.standby());
	}

	public static double monitorRefreshRate() {
		return AutoMode.refreshRate();
	}

	public static double smoothedRealFps() {
		return AutoMode.smoothedFps();
	}

	/** For tests: pretend the monitor runs at this refresh rate (0 = detect again). */
	public static void overrideMonitorRefreshRate(double hz) {
		AutoMode.overrideRefreshRate(hz);
	}

	public static double pacingPosition() {
		return PACER.position();
	}

	/** Share of on-screen time taken by blended frames; 0.5 means perfectly even pacing, -1 unknown. */
	public static double pacingBlendShare() {
		return PACER.blendShare();
	}

	public static double pacingFrameIntervalMs() {
		return PACER.realIntervalMs();
	}

	/**
	 * A point where no render pass is open (between ticks, between frame-graph passes, before the
	 * GUI...), so presenting the held frame is safe. Presents it once it is due.
	 */
	public static void checkpoint() {
		if (pendingPresent && PACER.isDue()) {
			presentPending();
		}
	}

	/**
	 * Right before the vanilla frame limiter sleeps. If the held frame becomes due during that
	 * sleep, wait until it is due, present it, and let the limiter sleep the rest.
	 */
	public static void beforeFrameLimiter(long limiterEndNs) {
		if (!pendingPresent) return;
		long due = PACER.dueTimeNs();
		if (due >= limiterEndNs) return;
		long remaining;
		while ((remaining = due - System.nanoTime()) > 0) {
			if (remaining > 1_000_000L) {
				LockSupport.parkNanos(remaining - 500_000L);
			} else {
				Thread.onSpinWait();
			}
		}
		presentPending();
	}

	/** Replaces vanilla's end-of-frame main render target blit to the window (before the buffer swap). */
	public static void blitToScreen(RenderTarget main) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		GpuTexture mainView = main.getColorTexture();
		realFrames++;
		countSecond(false);
		PACER.onRealFrame();
		AutoMode.update(PACER.realIntervalMs());
		boolean previousFrameBlended = lastFrameBlended;
		lastFrameBlended = false;
		if (pendingPresent) {
			// No checkpoint came late enough this frame; show it now rather than drop it.
			presentPending();
		}
		BlendMode mode = BlendConfig.mode;
		Minecraft minecraft = Minecraft.getInstance();
		// While the loading overlay is up, only vanilla shaders are available, so modded pipelines can't compile yet.
		boolean ready = !broken && minecraft.isGameLoadFinished() && minecraft.getOverlay() == null && main.getColorTexture() != null && mainView != null;
		if (mode == BlendMode.OFF || !ready || !isWarm()) {
			prevValid = false;
			pendingPresent = false;
			Reprojection.invalidate();
			Reprojection.endFrame();
			encoder.presentTexture(mainView);
			return;
		}

		ensureTargets(main.width, main.height);
		// In "only when needed" standby, frames are shown as is but the copies stay fresh, so
		// switching on later is seamless.
		// GPU saturation guard: when presents start waiting for the GPU, 2x uses the 1.5x rhythm for a
		// while (the driver can take 1.5 presents per real frame without blocking where 2 would stall).
		boolean degraded = mode == BlendMode.X2 && System.nanoTime() < degradedUntilNs;
		boolean wanted = (mode == BlendMode.X2 && !degraded) || (alternate = !alternate);
		if (degraded && !wanted) gpuSaturationSkips++;
		boolean insert = isActive() && prevValid && wanted;
		if (insert && !drawBlend(encoder, prevFrame.getColorTexture(), mainView)) {
			insert = false;
		}
		if (insert) {
			if (captureHook != null) captureHook.accept(blendFrame, main);
			encoder.presentTexture(blendFrame.getColorTexture());
			PACER.markBlendPresent(previousFrameBlended);
			lastFrameBlended = true;
			pendingPresent = true;
			blendedFramesShown++;
			countSecond(true);
		} else {
			encoder.presentTexture(mainView);
			pendingPresent = false;
		}

		encoder.copyTextureToTexture(main.getColorTexture(), prevFrame.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
		prevValid = true;
		Reprojection.endFrame();
	}

		/**
	 * A present had to wait for the GPU. Fall back to the 1.5x rhythm for a while; if full 2x stalls
	 * again soon after the last fallback ended, the next fallback lasts twice as long (up to 16 s).
	 */
	private static void onGpuSaturated(long now) {
		if (now < degradedUntilNs) return;
		boolean againSoon = degradedUntilNs != 0 && now - degradedUntilNs < 1_000_000_000L;
		degradeWindowNs = againSoon ? Math.min(degradeWindowNs * 2, DEGRADE_MAX_NS) : DEGRADE_MIN_NS;
		degradedUntilNs = now + degradeWindowNs;
	}

	/**
	 * Shows the real frame that was held back: a blit to the default framebuffer and a buffer swap.
	 * Checkpoints sit outside render passes, and OpenGL keeps the swap in order with earlier work.
	 */
	public static void presentPending() {
		if (!pendingPresent) return;
		pendingPresent = false;
		if (prevFrame == null || prevFrame.getColorTexture() == null) return;
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.getWindow().isMinimized()) return;

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.presentTexture(prevFrame.getColorTexture());
		PACER.markHeldPresent();
		long presentStart = System.nanoTime();
		GLFW.glfwSwapBuffers(minecraft.getWindow().getWindow());
		heldFramesShown++;
		// With VSync off, a swap that blocks means the GPU is the bottleneck: the driver already
		// holds as many frames as it allows. With VSync on, waiting is normal.
		long presentEnd = System.nanoTime();
		if (presentEnd - presentStart > SATURATION_BLOCK_NS && !minecraft.options.enableVsync().get()) {
			onGpuSaturated(presentEnd);
		}
	}

	private static void countSecond(boolean generated) {
		if (generated) {
			generatedThisSecond++;
			return;
		}
		realThisSecond++;
		long now = System.nanoTime();
		if (now - secondStart >= 1_000_000_000L) {
			generatedPerSecond = generatedThisSecond;
			realPerSecond = realThisSecond;
			generatedThisSecond = 0;
			realThisSecond = 0;
			secondStart = now;
		}
	}

	private static boolean drawBlend(CommandEncoder encoder, GpuTexture prev, GpuTexture cur) {
		boolean compiled;
		try {
			compiled = RenderSystem.getDevice().precompilePipeline(PIPELINE).isValid();
		} catch (RuntimeException e) {
			compiled = false;
		}
		if (!compiled) {
			LOGGER.error("Frame blend shader failed to compile; Blend Frames is disabled for this session.");
			broken = true;
			return false;
		}

		boolean reproject = Reprojection.available();
		Reprojection.Uniforms uniforms = Reprojection.uniforms(reproject);
		GpuTexture prevWorld = reproject ? Reprojection.previousWorld().getColorTexture() : prev;
		GpuTexture curWorld = reproject ? Reprojection.currentWorld().getColorTexture() : cur;
		var scene = reproject ? Reprojection.scene() : null;
		try (RenderPass pass = encoder.createRenderPass(blendFrame.getColorTexture(), OptionalInt.empty())) {
			pass.setPipeline(PIPELINE);
			pass.setUniform("PrevFromMid", uniforms.prevFromMid());
			pass.setUniform("CurFromMid", uniforms.curFromMid());
			pass.setUniform("Params", uniforms.params());
			pass.bindSampler("PrevFinal", prev);
			pass.bindSampler("CurFinal", cur);
			pass.bindSampler("PrevWorld", prevWorld);
			pass.bindSampler("CurWorld", curWorld);
			pass.bindSampler("CurScene", scene != null ? scene.getColorTexture() : cur);
			pass.bindSampler("HandDepth", scene != null ? scene.getDepthTexture()
				: Minecraft.getInstance().getMainRenderTarget().getDepthTexture());
			// 1.21.5 - 1.21.8 draw full-screen passes as an indexed quad, like vanilla's blits.
			RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
			pass.setVertexBuffer(0, RenderSystem.getQuadVertexBuffer());
			pass.setIndexBuffer(indices.getBuffer(6), indices.type());
			pass.drawIndexed(0, 6);
		}
		lastFrameReprojected = reproject;
		return true;
	}

	private static void ensureTargets(int width, int height) {
		if (prevFrame == null) {
			prevFrame = new TextureTarget("Blend Frames / Previous", width, height, false);
			blendFrame = new TextureTarget("Blend Frames / Blended", width, height, false);
			prevValid = false;
		} else if (prevFrame.width != width || prevFrame.height != height) {
			prevFrame.resize(width, height);
			blendFrame.resize(width, height);
			prevValid = false;
			pendingPresent = false;
		}
	}
}
