package dev.blendframes;

import com.mojang.blaze3d.platform.Monitor;
import net.minecraft.client.Minecraft;

// Minecraft 1.21.11 version: Monitor.getCurrentMode().
/**
 * "Only when needed": frame generation turns on while the real frame rate is below the refresh
 * rate of the monitor the game window is on, and off again once the game keeps up on its own.
 *
 * <p>To switch cleanly: the decision uses a smoothed frame rate with hysteresis and minimum hold
 * times, so it never flickers on and off; and while the frame rate is close to the threshold the
 * previous-frame copies are kept up to date ("standby"), so the first generated frame after
 * switching on already has everything it needs.
 */
final class AutoMode {
	private static final double ON_BELOW = 0.97;   // switch on below 97% of the refresh rate
	private static final double OFF_ABOVE = 1.03;  // switch off above 103%
	private static final double STANDBY_BELOW = 1.25;
	private static final long HOLD_ON_NS = 300_000_000L;
	private static final long HOLD_OFF_NS = 1_500_000_000L;
	private static final long MONITOR_CHECK_NS = 1_000_000_000L;

	private static boolean active;
	private static long conditionSinceNs;
	private static double refreshRate = 60;
	private static long lastMonitorCheckNs;
	private static double smoothedFps;

	private AutoMode() {}

	static boolean active() {
		return active;
	}

	static double refreshRate() {
		return refreshRate;
	}

	static double smoothedFps() {
		return smoothedFps;
	}

	/** Called once per real frame with the current real frame interval. */
	static void update(double realIntervalMs) {
		long now = System.nanoTime();
		if (now - lastMonitorCheckNs > MONITOR_CHECK_NS) {
			lastMonitorCheckNs = now;
			Monitor monitor = Minecraft.getInstance().getWindow().findBestMonitor();
			if (monitor != null && monitor.getCurrentMode().getRefreshRate() > 1) {
				refreshRate = monitor.getCurrentMode().getRefreshRate();
			}
		}
		if (realIntervalMs <= 0) return;
		double fps = 1000.0 / realIntervalMs;
		smoothedFps = smoothedFps <= 0 ? fps : smoothedFps * 0.95 + fps * 0.05;

		boolean wantChange = active ? smoothedFps > refreshRate * OFF_ABOVE : smoothedFps < refreshRate * ON_BELOW;
		if (!wantChange) {
			conditionSinceNs = 0;
			return;
		}
		if (conditionSinceNs == 0) {
			conditionSinceNs = now;
		} else if (now - conditionSinceNs >= (active ? HOLD_OFF_NS : HOLD_ON_NS)) {
			active = !active;
			conditionSinceNs = 0;
		}
	}

	/** Keep previous-frame copies fresh when close to switching on, so the switch is seamless. */
	static boolean standby() {
		return active || smoothedFps < refreshRate * STANDBY_BELOW;
	}

	/** For tests: pretend the monitor has this refresh rate (0 = detect again). */
	static void overrideRefreshRate(double hz) {
		if (hz > 0) {
			refreshRate = hz;
			lastMonitorCheckNs = Long.MAX_VALUE / 2;
		} else {
			lastMonitorCheckNs = 0;
		}
	}
}
