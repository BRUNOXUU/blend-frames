package dev.blendframes;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferUploader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Frame blending: once real frame B is rendered, an in-between frame C = mix(A, B) is
 * presented first, and B itself is presented partway through rendering the next frame.
 * Display order: A, C, B, C', B', ...
 *
 * <p>Minecraft 1.21 - 1.21.4 version: these versions have no render pipelines or GPU device, so
 * the blend runs as a small OpenGL program of its own. State changes go through GlStateManager so
 * its caches stay correct, frames reach the window with vanilla's blitToScreen and a buffer swap,
 * and copies between render targets are framebuffer blits.
 */
public final class FrameBlender {
	private static final String VERTEX_SHADER = """
		#version 150

		out vec2 texCoord;

		void main() {
		    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
		    texCoord = p;
		    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
		}
		""";
	private static final String[] SAMPLERS = {"PrevFinal", "CurFinal", "PrevWorld", "CurWorld", "CurScene", "HandDepth"};

	private static int program;
	private static int vertexArray;
	private static int prevFromMidLocation = -1;
	private static int curFromMidLocation = -1;
	private static int paramsLocation = -1;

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
	/** Held frames presented while the game had one of its own render targets bound (for tests). */
	public static long midFramePresents;
	/** Test only: check that every present really reaches the window's back buffer. */
	public static volatile boolean verifyPresents;
	public static long verifiedPresents;
	public static long presentMismatches;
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
	 * A point where nothing is being drawn (between ticks, between frame-graph passes, before the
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
	public static void blitToScreen(RenderTarget main, int windowWidth, int windowHeight) {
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
		boolean ready = !broken && minecraft.getOverlay() == null && main.getColorTextureId() > 0;
		if (mode == BlendMode.OFF || !ready || !isWarm()) {
			prevValid = false;
			pendingPresent = false;
			Reprojection.invalidate();
			Reprojection.endFrame();
			main.blitToScreen(windowWidth, windowHeight);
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
		if (insert && !drawBlend(prevFrame, main)) {
			insert = false;
		}
		if (insert) {
			if (captureHook != null) captureHook.accept(blendFrame, main);
			presentToScreen(blendFrame, windowWidth, windowHeight);
			PACER.markBlendPresent(previousFrameBlended);
			lastFrameBlended = true;
			pendingPresent = true;
			blendedFramesShown++;
			countSecond(true);
		} else {
			main.blitToScreen(windowWidth, windowHeight);
			pendingPresent = false;
		}

		copy(main, prevFrame, false);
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
	 * Checkpoints sit between draws, and OpenGL keeps the swap in order with earlier work.
	 */
	public static void presentPending() {
		if (!pendingPresent) return;
		pendingPresent = false;
		if (prevFrame == null || prevFrame.getColorTextureId() <= 0) return;
		Minecraft minecraft = Minecraft.getInstance();
		if (GLFW.glfwGetWindowAttrib(minecraft.getWindow().getWindow(), GLFW.GLFW_ICONIFIED) != 0) return;

		if (GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) != 0) midFramePresents++;
		presentToScreen(prevFrame, minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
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

	/**
	 * Copies a frame to the window's back buffer. Vanilla's blitToScreen draws into whatever
	 * framebuffer is bound, which in the middle of a frame is the game's own target, so the window
	 * framebuffer is bound explicitly here and the game's bindings (and scissor test) are restored.
	 */
	private static void presentToScreen(RenderTarget frame, int windowWidth, int windowHeight) {
		int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		if (scissor) GlStateManager._disableScissorTest();
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.frameBufferId);
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, 0);
		boolean sameSize = frame.width == windowWidth && frame.height == windowHeight;
		GlStateManager._glBlitFrameBuffer(0, 0, frame.width, frame.height, 0, 0, windowWidth, windowHeight,
			GL11.GL_COLOR_BUFFER_BIT, sameSize ? GL11.GL_NEAREST : GL11.GL_LINEAR);
		if (verifyPresents && sameSize) verifyPresent(frame);
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
		if (scissor) GlStateManager._enableScissorTest();
	}

	/** Test only: the window's back buffer must now hold exactly this frame (a few pixels are compared). */
	private static void verifyPresent(RenderTarget frame) {
		int x = frame.width / 2 - 8;
		int y = frame.height / 2 - 8;
		java.nio.ByteBuffer expected = org.lwjgl.BufferUtils.createByteBuffer(16 * 16 * 4);
		java.nio.ByteBuffer actual = org.lwjgl.BufferUtils.createByteBuffer(16 * 16 * 4);
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.frameBufferId);
		GL11.glReadPixels(x, y, 16, 16, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, expected);
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
		GL11.glReadBuffer(GL11.GL_BACK);
		GL11.glReadPixels(x, y, 16, 16, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, actual);
		verifiedPresents++;
		if (!expected.equals(actual)) presentMismatches++;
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

	/** Copies the color (and optionally depth) image of one render target into another of the same size. */
	static void copy(RenderTarget from, RenderTarget to, boolean depth) {
		int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		if (scissor) GlStateManager._disableScissorTest();
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.frameBufferId);
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
		GlStateManager._glBlitFrameBuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height,
			GL11.GL_COLOR_BUFFER_BIT | (depth ? GL11.GL_DEPTH_BUFFER_BIT : 0), GL11.GL_NEAREST);
		GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
		GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
		if (scissor) GlStateManager._enableScissorTest();
	}

	private static boolean drawBlend(RenderTarget prev, RenderTarget cur) {
		if (program == 0 && !compileProgram()) {
			LOGGER.error("Frame blend shader failed to compile; Blend Frames is disabled for this session.");
			broken = true;
			return false;
		}

		boolean reproject = Reprojection.available();
		Reprojection.Uniforms uniforms = Reprojection.uniforms(reproject);
		RenderTarget scene = reproject ? Reprojection.scene() : null;
		int[] textures = {
			prev.getColorTextureId(),
			cur.getColorTextureId(),
			reproject ? Reprojection.previousWorld().getColorTextureId() : prev.getColorTextureId(),
			reproject ? Reprojection.currentWorld().getColorTextureId() : cur.getColorTextureId(),
			scene != null ? scene.getColorTextureId() : cur.getColorTextureId(),
			scene != null ? scene.getDepthTextureId() : Minecraft.getInstance().getMainRenderTarget().getDepthTextureId(),
		};

		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, blendFrame.frameBufferId);
		GlStateManager._viewport(0, 0, blendFrame.width, blendFrame.height);
		GlStateManager._disableBlend();
		GlStateManager._disableDepthTest();
		GlStateManager._disableCull();
		GlStateManager._disableScissorTest();
		GlStateManager._depthMask(false);
		GlStateManager._colorMask(true, true, true, true);
		GlStateManager._glUseProgram(program);
		for (int i = 0; i < textures.length; i++) {
			GlStateManager._activeTexture(GL13.GL_TEXTURE0 + i);
			GlStateManager._bindTexture(textures[i]);
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			FloatBuffer matrix = stack.mallocFloat(16);
			GlStateManager._glUniformMatrix4(prevFromMidLocation, false, uniforms.prevFromMid().get(matrix));
			GlStateManager._glUniformMatrix4(curFromMidLocation, false, uniforms.curFromMid().get(matrix));
			GlStateManager._glUniform4(paramsLocation, stack.floats(uniforms.params()));
		}
		GlStateManager._glBindVertexArray(vertexArray);
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
		GlStateManager._glBindVertexArray(0);
		// Vanilla's immediate-mode drawing remembers the last vertex array it bound.
		BufferUploader.invalidate();
		for (int i = textures.length - 1; i >= 0; i--) {
			GlStateManager._activeTexture(GL13.GL_TEXTURE0 + i);
			GlStateManager._bindTexture(0);
		}
		GlStateManager._glUseProgram(0);
		GlStateManager._depthMask(true);
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		lastFrameReprojected = reproject;
		return true;
	}

	private static boolean compileProgram() {
		String fragment;
		try (InputStream in = FrameBlender.class.getResourceAsStream("/assets/blendframes/shaders/core/frame_blend.fsh")) {
			if (in == null) return false;
			fragment = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.error("Could not read the frame blend shader", e);
			return false;
		}
		int vs = compileShader(GL20.GL_VERTEX_SHADER, VERTEX_SHADER);
		int fs = compileShader(GL20.GL_FRAGMENT_SHADER, fragment);
		if (vs == 0 || fs == 0) {
			if (vs != 0) GL20.glDeleteShader(vs);
			if (fs != 0) GL20.glDeleteShader(fs);
			return false;
		}
		int id = GL20.glCreateProgram();
		GL20.glAttachShader(id, vs);
		GL20.glAttachShader(id, fs);
		GL20.glLinkProgram(id);
		GL20.glDeleteShader(vs);
		GL20.glDeleteShader(fs);
		if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
			LOGGER.error("Frame blend program failed to link: {}", GL20.glGetProgramInfoLog(id));
			GL20.glDeleteProgram(id);
			return false;
		}
		GlStateManager._glUseProgram(id);
		for (int i = 0; i < SAMPLERS.length; i++) {
			GlStateManager._glUniform1i(GlStateManager._glGetUniformLocation(id, SAMPLERS[i]), i);
		}
		GlStateManager._glUseProgram(0);
		prevFromMidLocation = GlStateManager._glGetUniformLocation(id, "PrevFromMid");
		curFromMidLocation = GlStateManager._glGetUniformLocation(id, "CurFromMid");
		paramsLocation = GlStateManager._glGetUniformLocation(id, "Params");
		vertexArray = GlStateManager._glGenVertexArrays();
		program = id;
		return true;
	}

	private static int compileShader(int type, String source) {
		int id = GL20.glCreateShader(type);
		GL20.glShaderSource(id, source);
		GL20.glCompileShader(id);
		if (GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
			LOGGER.error("Frame blend shader failed to compile: {}", GL20.glGetShaderInfoLog(id));
			GL20.glDeleteShader(id);
			return 0;
		}
		return id;
	}

	private static void ensureTargets(int width, int height) {
		if (prevFrame == null) {
			prevFrame = Targets.create(width, height, false);
			blendFrame = Targets.create(width, height, false);
			prevValid = false;
		} else if (prevFrame.width != width || prevFrame.height != height) {
			Targets.resize(prevFrame, width, height);
			Targets.resize(blendFrame, width, height);
			prevValid = false;
			pendingPresent = false;
		}
	}
}
