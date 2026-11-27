package dev.blendframes.test;

import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import dev.blendframes.FrameBlender;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dev-only performance run (-Dblendframes.perfCycle=true, see `runClient -PperfRun`): once in a
 * world, turns the camera at a constant speed and steps through phases (mod off / 2x / 1.5x,
 * uncapped and with a low FPS cap), logging average FPS, 1% low and displayed frames for each.
 * Lives in the test source set, so none of it ships in the mod.
 */
public final class PerfCycle {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes-perf");
	private static final boolean ENABLED = Boolean.getBoolean("blendframes.perfCycle");
	private static final long WARMUP_NS = 15_000_000_000L;
	private static final long PHASE_NS = 7_000_000_000L;
	private static final long SETTLE_NS = 1_500_000_000L;

	private record Phase(String name, BlendMode mode, int fpsCap) {}

	private static final Phase[] PHASES = {
		new Phase("uncapped", BlendMode.OFF, 260),
		new Phase("uncapped", BlendMode.X2, 260),
		new Phase("uncapped", BlendMode.X1_5, 260),
		new Phase("uncapped", BlendMode.OFF, 260),
		new Phase("uncapped", BlendMode.X2, 260),
		new Phase("uncapped", BlendMode.X1_5, 260),
		new Phase("cap120", BlendMode.OFF, 120),
		new Phase("cap120", BlendMode.X2, 120),
		new Phase("cap60", BlendMode.OFF, 60),
		new Phase("cap60", BlendMode.X2, 60),
		new Phase("cap30", BlendMode.OFF, 30),
		new Phase("cap30", BlendMode.X2, 30),
		new Phase("cap20", BlendMode.OFF, 20),
		new Phase("cap20", BlendMode.X2, 20),
	};

	private static long worldSinceNs;
	private static int phase = -1;
	private static long phaseStartNs;
	private static long lastFrameNs;
	private static final float[] intervals = new float[60000];
	private static int count;
	private static long blendedAtStart;
	private static long skipsAtStart;

	private PerfCycle() {}

	public static void onFrame(Minecraft mc) {
		if (!ENABLED) return;
		long now = System.nanoTime();
		if (mc.level == null || mc.player == null || mc.gui.overlay() != null) {
			worldSinceNs = 0;
			return;
		}
		if (worldSinceNs == 0) {
			worldSinceNs = now;
			return;
		}
		if (phase < 0) {
			if (now - worldSinceNs < WARMUP_NS) return;
			CameraSpin.start(mc, 45f);
			startPhase(mc, 0, now);
			return;
		}

		boolean measuring = now - phaseStartNs > SETTLE_NS;
		if (measuring && lastFrameNs != 0 && count < intervals.length) {
			intervals[count++] = (now - lastFrameNs) / 1e6f;
		} else if (!measuring) {
			blendedAtStart = FrameBlender.blendedFramesShown;
			skipsAtStart = FrameBlender.gpuSaturationSkips;
			PerfProbe.reset();
		}
		lastFrameNs = now;

		if (now - phaseStartNs < SETTLE_NS + PHASE_NS) return;
		report(PHASES[phase]);
		if (phase + 1 < PHASES.length) {
			startPhase(mc, phase + 1, now);
		} else {
			LOGGER.info("PERF DONE");
			CameraSpin.stop();
			mc.stop();
		}
	}

	private static void startPhase(Minecraft mc, int index, long now) {
		phase = index;
		Phase p = PHASES[index];
		BlendConfig.mode = p.mode();
		mc.options.framerateLimit().set(p.fpsCap());
		phaseStartNs = now;
		lastFrameNs = 0;
		count = 0;
	}

	private static void report(Phase p) {
		float[] sorted = Arrays.copyOf(intervals, count);
		Arrays.sort(sorted);
		int n = sorted.length;
		if (n == 0) return;
		double total = 0;
		for (float v : sorted) total += v;
		double seconds = total / 1000.0;
		double avgFps = n / seconds;
		int worst = Math.max(1, n / 100);
		double worstTotal = 0;
		for (int i = n - worst; i < n; i++) worstTotal += sorted[i];
		double low1 = worst / (worstTotal / 1000.0);
		long generated = FrameBlender.blendedFramesShown - blendedAtStart;
		double shownFps = (n + generated) / seconds;
		LOGGER.info(String.format(
			"PERF %-8s mode=%-4s realFps=%6.1f 1%%low=%6.1f avgFrameMs=%6.2f maxFrameMs=%6.2f shownFps=%6.1f blendShare=%s | cpu blit=%s held=%s swap=%s | gpuSkips=%d",
			p.name(), p.mode(), avgFps, low1, total / n, sorted[n - 1], shownFps,
			String.format("%.3f", FrameBlender.pacingBlendShare()), PerfProbe.describe(PerfProbe.BLIT), PerfProbe.describe(PerfProbe.HELD), PerfProbe.describe(PerfProbe.SWAP),
			FrameBlender.gpuSaturationSkips - skipsAtStart));
	}
}
