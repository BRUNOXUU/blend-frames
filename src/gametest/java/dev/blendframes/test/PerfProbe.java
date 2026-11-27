package dev.blendframes.test;

/** Dev-only CPU timers for the mod's per-frame work, read by PerfCycle. */
public final class PerfProbe {
	public static final int BLIT = 0;  // end-of-frame blit: blend pass, copies, surface blit
	public static final int HELD = 1;  // presenting the held real frame (blit, submit, present, acquire)
	public static final int SWAP = 2;  // just the surface present() call inside the held present

	private static final long[] startNs = new long[3];
	private static final long[] totalNs = new long[3];
	private static final long[] maxNs = new long[3];
	private static final long[] calls = new long[3];

	private PerfProbe() {}

	public static void start(int which) {
		startNs[which] = System.nanoTime();
	}

	public static void end(int which) {
		long d = System.nanoTime() - startNs[which];
		totalNs[which] += d;
		maxNs[which] = Math.max(maxNs[which], d);
		calls[which]++;
	}

	public static void reset() {
		for (int i = 0; i < 3; i++) {
			totalNs[i] = 0;
			maxNs[i] = 0;
			calls[i] = 0;
		}
	}

	/** "avg/max ms" for one timer. */
	public static String describe(int which) {
		if (calls[which] == 0) return "-";
		return String.format("%.3f/%.2fms", totalNs[which] / 1e6 / calls[which], maxNs[which] / 1e6);
	}
}
