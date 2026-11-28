package dev.blendframes;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import dev.blendframes.compat.Gfx;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Frame blending: once real frame B is rendered, an in-between frame C = mix(A, B) is
 * presented first, and B itself is presented partway through rendering the next frame.
 * Display order: A, C, B, C', B', ...
 */
public final class FrameBlender {
	public static final RenderPipeline PIPELINE = RenderPipeline.builder()
		.withLocation(Identifier.fromNamespaceAndPath("blendframes", "pipeline/frame_blend"))
		.withVertexShader("core/screenquad")
		.withFragmentShader(Identifier.fromNamespaceAndPath("blendframes", "core/frame_blend"))
		.withBindGroupLayout(
			Gfx.samplers(BindGroupLayout.builder().withUniform("ReprojectInfo", UniformType.UNIFORM_BUFFER),
				"PrevFinal", "CurFinal", "PrevWorld", "CurWorld", "CurScene", "HandDepth")
				.build()
		)
		.withColorTargetState(ColorTargetState.DEFAULT)
		.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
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
			presentPending(Minecraft.getInstance().windowSurface());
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
		presentPending(Minecraft.getInstance().windowSurface());
	}

	/** Replaces vanilla's end-of-frame blit of the main render target to the window surface. */
	public static void blitToSurface(GpuSurface surface, CommandEncoder encoder, GpuTextureView mainView) {
		realFrames++;
		countSecond(false);
		PACER.onRealFrame();
		AutoMode.update(PACER.realIntervalMs());
		boolean previousFrameBlended = lastFrameBlended;
		lastFrameBlended = false;
		if (pendingPresent) {
			// No checkpoint came late enough this frame; show it now rather than drop it.
			presentPending(surface);
		}
		BlendMode mode = BlendConfig.mode;
		Minecraft minecraft = Minecraft.getInstance();
		RenderTarget main = minecraft.gameRenderer.mainRenderTarget();
		// While the loading overlay is up, only vanilla shaders are available, so modded pipelines can't compile yet.
		boolean ready = !broken && minecraft.gui.overlay() == null && main.getColorTexture() != null;
		if (mode == BlendMode.OFF || !ready || !isWarm()) {
			prevValid = false;
			pendingPresent = false;
			Reprojection.invalidate();
			Reprojection.endFrame();
			surface.blitFromTexture(encoder, mainView);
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
		if (insert && !drawBlend(encoder, prevFrame.getColorTextureView(), mainView)) {
			insert = false;
		}
		if (insert) {
			if (captureHook != null) captureHook.accept(blendFrame, main);
			surface.blitFromTexture(encoder, blendFrame.getColorTextureView());
			PACER.markBlendPresent(encoder, previousFrameBlended);
			lastFrameBlended = true;
			pendingPresent = true;
			blendedFramesShown++;
			countSecond(true);
		} else {
			surface.blitFromTexture(encoder, mainView);
			pendingPresent = false;
		}

		encoder.copyTextureToTexture(main.getColorTexture(), prevFrame.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
		prevValid = true;
		Reprojection.endFrame();
	}

	/** Shows the real frame that was held back. Works whether or not vanilla currently holds a surface texture. */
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

	private static @Nullable Boolean submitBeforePresent;

	private static boolean needsSubmitBeforePresent() {
		if (submitBeforePresent == null) {
			String backend = RenderSystem.getDevice().getDeviceInfo().backendName();
			submitBeforePresent = backend == null || !backend.toLowerCase(java.util.Locale.ROOT).contains("gl");
			LOGGER.info("Graphics backend '{}': held-frame present {} its own submit", backend,
				submitBeforePresent ? "needs" : "skips");
		}
		return submitBeforePresent;
	}

	/**
	 * Whether another mod still holds a render pass open on the device's encoder. Shader engines
	 * such as Vitrail (and Voxy's LOD passes under it) keep a pass open across frame-graph
	 * boundaries, where a checkpoint would otherwise present and the frontend refuses it.
	 */
	private static boolean renderPassOpen() {
		Object encoder = RenderSystem.getDevice().createCommandEncoder();
		if (encoder.getClass() != passCheckClass) {
			passCheckClass = encoder.getClass();
			passCheck = findPassCheck(passCheckClass);
		}
		if (passCheck == null) return false;
		try {
			return (boolean) passCheck.invoke(encoder);
		} catch (ReflectiveOperationException e) {
			passCheck = null;
			return false;
		}
	}

	// isInRenderPass() is public on 26.3's frontend encoder and protected on older CommandEncoders,
	// so it is looked up once per encoder class. Minecraft 26.x ships unobfuscated, so the name holds.
	private static Class<?> passCheckClass;
	private static java.lang.reflect.@Nullable Method passCheck;

	private static java.lang.reflect.@Nullable Method findPassCheck(Class<?> type) {
		for (Class<?> c = type; c != null; c = c.getSuperclass()) {
			try {
				java.lang.reflect.Method m = c.getDeclaredMethod("isInRenderPass");
				if (m.getReturnType() != boolean.class) continue;
				m.setAccessible(true);
				return m;
			} catch (NoSuchMethodException ignored) {
			} catch (RuntimeException e) {
				LOGGER.warn("Cannot read the render pass state; presenting at checkpoints anyway", e);
				return null;
			}
		}
		return null;
	}

	public static void presentPending(GpuSurface surface) {
		if (!pendingPresent) return;
		// Keep it pending: the next checkpoint, or the end-of-frame blit at the latest, shows it.
		if (renderPassOpen()) return;
		pendingPresent = false;
		if (prevFrame == null) return;

		boolean vanillaHoldsTexture = surface.isAcquired();
		if (!vanillaHoldsTexture) {
			try {
				surface.acquireNextTexture();
			} catch (SurfaceException | RuntimeException e) {
				return; // e.g. minimized or resizing: just skip this frame
			}
			if (!surface.isAcquired()) return;
		}

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		surface.blitFromTexture(encoder, prevFrame.getColorTextureView());
		PACER.markHeldPresent(encoder);
		// Each submit() counts as a frame for the backend's "2 submits in flight" limit, so an extra
		// submit here halves how far the CPU may run ahead of the GPU and causes stalls when the GPU
		// is the bottleneck. OpenGL issues commands immediately and the swap keeps them in order, so
		// the submit is only needed on Vulkan, where the present waits for submitted work.
		long presentStart = System.nanoTime();
		if (needsSubmitBeforePresent()) {
			encoder.submit();
		}
		surface.present();
		heldFramesShown++;
		// With VSync off, a present (or submit) that blocks means the GPU is the bottleneck: the
		// driver already holds as many frames as it allows. With VSync on, waiting is normal.
		long presentEnd = System.nanoTime();
		if (presentEnd - presentStart > SATURATION_BLOCK_NS && !Minecraft.getInstance().options.enableVsync().get()) {
			onGpuSaturated(presentEnd);
		}
		if (vanillaHoldsTexture) {
			try {
				surface.acquireNextTexture();
			} catch (SurfaceException ignored) {
				// Vanilla checks isAcquired() before its own blit, so this frame just will not be shown.
			}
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

	private static boolean drawBlend(CommandEncoder encoder, GpuTextureView prev, GpuTextureView cur) {
		Object pipeline;
		try {
			pipeline = Gfx.compile(PIPELINE);
		} catch (RuntimeException e) {
			pipeline = null;
		}
		if (pipeline == null) {
			LOGGER.error("Frame blend shader failed to compile; Blend Frames is disabled for this session.");
			broken = true;
			return false;
		}

		boolean reproject = Reprojection.available();
		var buffer = Reprojection.writeUniforms(reproject);
		GpuTextureView prevWorld = reproject ? Reprojection.previousWorld().getColorTextureView() : prev;
		GpuTextureView curWorld = reproject ? Reprojection.currentWorld().getColorTextureView() : cur;
		var scene = reproject ? Reprojection.scene() : null;
		var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		try (RenderPass pass = encoder.createRenderPass(() -> "Blend Frames", blendFrame.getColorTextureView(), Optional.empty())) {
			Gfx.setPipeline(pass, PIPELINE, pipeline);
			pass.setUniform("ReprojectInfo", buffer);
			Gfx.bindSampler(pass, "PrevFinal", prev, nearest);
			Gfx.bindSampler(pass, "CurFinal", cur, nearest);
			Gfx.bindSampler(pass, "PrevWorld", prevWorld, linear);
			Gfx.bindSampler(pass, "CurWorld", curWorld, linear);
			Gfx.bindSampler(pass, "CurScene", scene != null ? scene.getColorTextureView() : cur, nearest);
			Gfx.bindSampler(pass, "HandDepth", scene != null ? scene.getDepthTextureView()
				: Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView(), nearest);
			pass.draw(3, 1, 0, 0);
		}
		lastFrameReprojected = reproject;
		return true;
	}

	private static void ensureTargets(int width, int height) {
		if (prevFrame == null) {
			prevFrame = Gfx.colorTarget("Blend Frames / Previous", width, height);
			blendFrame = Gfx.colorTarget("Blend Frames / Blended", width, height);
			prevValid = false;
		} else if (prevFrame.width != width || prevFrame.height != height) {
			prevFrame.resize(width, height);
			blendFrame.resize(width, height);
			prevValid = false;
			pendingPresent = false;
		}
	}
}
