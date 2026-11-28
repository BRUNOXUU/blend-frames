package dev.blendframes;

import java.util.OptionalLong;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.ARBTimerQuery;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GLCapabilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides when the held real frame is presented so that the blended frame and the real frame
 * stay on screen for equal time.
 *
 * <p>The held frame becomes due at {@code blendPresentTime + position * realFrameInterval}; it is
 * presented at the first safe checkpoint after that (between game ticks, inside the frame
 * limiter's wait, between frame-graph passes, before the GUI...). Because the GPU shows images in
 * submission order, CPU time alone isn't enough: a GPU timestamp is written right before every
 * present, and a few frames later the measured on-screen times are compared and {@code position}
 * is nudged until both frames get half the interval. That works whether the game is CPU- or
 * GPU-bound and at any frame rate or refresh rate.
 *
 * <p>Minecraft 1.21.11 version: the timestamps are OpenGL timestamp queries.
 */
final class FramePacer {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes");
	private static final int RING = 8;
	private static final int READ_DELAY = 4;
	private static final double GAIN = 0.05;
	private static final long MAX_INTERVAL_NS = 250_000_000L;

	private int @Nullable [] queries;
	private boolean queriesFailed;

	/** One cycle = a blended frame C_k followed by its held real frame B_k. */
	private long cycle;
	private final boolean[] hasBlend = new boolean[RING];
	private final boolean[] hasHeld = new boolean[RING];
	private final boolean[] consecutive = new boolean[RING];

	private long blendPresentNs;
	private long lastRealNs;
	private double realIntervalNs = 1e9 / 60;
	/** Fraction of the real frame interval after the blended frame at which the held frame is due. */
	private double position = 0.5;
	/** Smoothed share of on-screen time taken by the blended frame; 0.5 is perfectly even, -1 unknown. */
	private double blendShare = -1;

	/** Called once per real frame, at the end-of-frame blit. */
	void onRealFrame() {
		long now = System.nanoTime();
		long dt = now - this.lastRealNs;
		this.lastRealNs = now;
		if (dt > 0 && dt < MAX_INTERVAL_NS) {
			this.realIntervalNs = this.realIntervalNs * 0.9 + dt * 0.1;
		}
	}

	long dueTimeNs() {
		return this.blendPresentNs + (long) (this.position * this.realIntervalNs);
	}

	boolean isDue() {
		return System.nanoTime() >= this.dueTimeNs();
	}

	void markBlendPresent(boolean previousFrameBlended) {
		this.readResults();
		this.cycle++;
		int slot = this.slot(this.cycle);
		this.hasBlend[slot] = false;
		this.hasHeld[slot] = false;
		// Feedback only makes sense when C_k and C_k+1 are one real frame apart (2x mode).
		this.consecutive[slot] = previousFrameBlended;
		this.blendPresentNs = System.nanoTime();
		if (this.writeTimestamp(slot * 2)) this.hasBlend[slot] = true;
	}

	void markHeldPresent() {
		int slot = this.slot(this.cycle);
		if (this.writeTimestamp(slot * 2 + 1)) this.hasHeld[slot] = true;
	}

	double position() {
		return this.position;
	}

	double blendShare() {
		return this.blendShare;
	}

	double realIntervalMs() {
		return this.realIntervalNs / 1e6;
	}

	private boolean writeTimestamp(int index) {
		int[] queries = this.queries();
		if (queries == null) return false;
		ARBTimerQuery.glQueryCounter(queries[index], ARBTimerQuery.GL_TIMESTAMP);
		return true;
	}

	/** The timestamp once the GPU has written it; never waits. */
	private OptionalLong value(int index) {
		int id = this.queries[index];
		if (GL15.glGetQueryObjecti(id, GL15.GL_QUERY_RESULT_AVAILABLE) == 0) return OptionalLong.empty();
		return OptionalLong.of(ARBTimerQuery.glGetQueryObjecti64(id, GL15.GL_QUERY_RESULT));
	}

	/** Cycle k: blended frame on screen from C_k to B_k, held frame from B_k to C_k+1. */
	private void readResults() {
		long k = this.cycle - READ_DELAY;
		if (this.queries == null || k < 1) return;
		int cur = this.slot(k);
		int next = this.slot(k + 1);
		if (!this.hasBlend[cur] || !this.hasHeld[cur] || !this.hasBlend[next] || !this.consecutive[next]) return;

		OptionalLong blend = this.value(cur * 2);
		OptionalLong held = this.value(cur * 2 + 1);
		OptionalLong nextBlend = this.value(next * 2);
		if (blend.isEmpty() || held.isEmpty() || nextBlend.isEmpty()) return;

		long blendTime = held.getAsLong() - blend.getAsLong();
		long heldTime = nextBlend.getAsLong() - held.getAsLong();
		if (blendTime < 0 || heldTime < 0 || blendTime + heldTime == 0) return;

		double share = (double) blendTime / (blendTime + heldTime);
		this.blendShare = this.blendShare < 0 ? share : this.blendShare * 0.9 + share * 0.1;
		// Blended frame on screen too briefly -> make the held frame due later, and vice versa.
		this.position = Math.clamp(this.position + GAIN * (0.5 - share), 0.0, 1.0);
	}

	private int @Nullable [] queries() {
		if (this.queries == null && !this.queriesFailed) {
			try {
				// Core in OpenGL 3.3; 1.21.6 - 1.21.8 create a 3.2 context, where ARB_timer_query provides them.
				GLCapabilities caps = GL.getCapabilities();
				if (!caps.OpenGL33 && !caps.GL_ARB_timer_query) throw new IllegalStateException("GL timestamp queries not supported");
				int[] ids = new int[RING * 2];
				GL15.glGenQueries(ids);
				this.queries = ids;
			} catch (RuntimeException e) {
				this.queriesFailed = true;
				LOGGER.warn("GPU timestamps unavailable; frame pacing uses CPU timing only", e);
			}
		}
		return this.queries;
	}

	private int slot(long n) {
		return (int) (n % RING);
	}
}
