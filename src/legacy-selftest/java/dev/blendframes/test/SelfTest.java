package dev.blendframes.test;

import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import dev.blendframes.FrameBlender;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Self-driving client test for Minecraft 1.21 - 1.21.3, where Fabric API has no client game test
 * module. Only active with -Dblendframes.selftest=true (the runSelftest task): creates a world,
 * runs the same checks as the 1.21.4+ client test, logs RESULT lines and "SELFTEST PASS" or
 * "SELFTEST FAIL", then closes the game.
 */
public class SelfTest implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes-test");
	private static volatile long ticks;
	private static final List<String> failures = new ArrayList<>();

	@Override
	public void onInitializeClient() {
		if (!Boolean.getBoolean("blendframes.selftest")) return;
		ClientTickEvents.END_CLIENT_TICK.register(mc -> ticks++);
		Thread thread = new Thread(SelfTest::runSafely, "Blend Frames self-test");
		thread.setDaemon(true);
		thread.start();
	}

	private static void runSafely() {
		try {
			run();
		} catch (Throwable t) {
			LOGGER.error("Self-test crashed", t);
			failures.add("crash: " + t);
		}
		if (failures.isEmpty()) {
			LOGGER.info("SELFTEST PASS");
		} else {
			LOGGER.error("SELFTEST FAIL: {}", failures);
		}
		onClient(mc -> {
			mc.stop();
			return null;
		});
	}

	private static void run() throws Exception {
		waitFor(mc -> mc.isGameLoadFinished() && mc.getOverlay() == null && mc.screen != null, 6000);
		onClient(mc -> {
			// A fresh game directory opens the accessibility onboarding screen first.
			if (!(mc.screen instanceof TitleScreen)) {
				mc.options.onboardAccessibility = false;
				mc.options.save();
				mc.setScreen(new TitleScreen());
			}
			return null;
		});
		waitTicks(10);
		onClient(mc -> {
			mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
			mc.options.framerateLimit().set(120);
			mc.options.enableVsync().set(false);
			BlendConfig.mode = BlendMode.X2;
			BlendConfig.auto = false;
			BlendConfig.reprojection = true;
			SelfTestWorld.create(mc, "blendframes-selftest", 8675309L);
			return null;
		});
		waitFor(mc -> mc.level != null && mc.player != null && mc.screen == null, 6000);
		waitTicks(100);
		buildArena();

		long[] x2 = measure(BlendMode.X2);
		double share = onClient(mc -> FrameBlender.pacingBlendShare());
		LOGGER.info("RESULT pacing: blendShare={} position={} frameIntervalMs={}",
			share, onClient(mc -> FrameBlender.pacingPosition()), onClient(mc -> FrameBlender.pacingFrameIntervalMs()));
		check(share < 0 || (share > 0.2 && share < 0.8), "pacing far from even: blended frames get " + share + " of screen time");

		onClient(mc -> BlendConfig.reprojection = false);
		lowFpsRun(20, false);
		onClient(mc -> BlendConfig.reprojection = true);
		lowFpsRun(20, true);
		uncappedRun();
		onClient(mc -> {
			mc.options.framerateLimit().set(120);
			return null;
		});

		long[] x15 = measure(BlendMode.X1_5);
		long[] off = measure(BlendMode.OFF);
		LOGGER.info("RESULT 2x: blended={} held={} frames={}", x2[0], x2[1], x2[2]);
		LOGGER.info("RESULT 1.5x: blended={} held={} frames={}", x15[0], x15[1], x15[2]);
		LOGGER.info("RESULT off: blended={} held={} frames={}", off[0], off[1], off[2]);
		check(!onClient(mc -> FrameBlender.isBroken()), "blend shader failed to compile");
		check(x2[0] > 0 && x2[0] >= x2[2] - 2, "2x should blend after (almost) every real frame");
		check(Math.abs(x2[0] - x2[1]) <= 1, "2x: every blended frame must be followed by its held real frame");
		check(x15[0] > 0 && Math.abs(x15[0] * 2 - x15[2]) <= 3, "1.5x should blend after every other real frame");
		check(off[0] == 0 && off[1] <= 1, "off mode must not insert frames");

		onClient(mc -> {
			BlendConfig.mode = BlendMode.X2;
			showSodiumExtraFps();
			CameraSpin.start(mc, 30f);
			return null;
		});
		waitTicks(40);
		onClient(mc -> {
			saveTarget(mc.getMainRenderTarget(), Path.of("blendframes-world-2x.png"));
			CameraSpin.stop();
			return null;
		});
		LOGGER.info("RESULT hud: generated/s={} real/s={}", onClient(mc -> FrameBlender.generatedPerSecond), onClient(mc -> FrameBlender.realPerSecond));

		// Video settings: the Frame Blending button is added (VideoSettingsScreenMixin).
		onClient(mc -> {
			mc.setScreen(SelfTestWorld.videoSettings(mc));
			return null;
		});
		waitTicks(5);
		List<String> video = onClient(mc -> widgetLabels(mc.screen));
		LOGGER.info("RESULT video settings: {}", video.stream().filter(l -> l.startsWith("Frame Blending")).toList());
		check(video.stream().anyMatch(l -> l.equals("Frame Blending: 2x")), "Frame Blending option missing from Video Settings");

		// Sodium settings tab (only where Sodium has a config API).
		String sodiumTab = onClient(mc -> SodiumTabCheck.run((ok, message) -> check(ok, message)));
		LOGGER.info("RESULT sodium tab: {}", sodiumTab);

		// Mod Menu: our config screen opens and lists every option.
		onClient(mc -> {
			mc.setScreen(new dev.blendframes.BlendConfigScreen(null));
			return null;
		});
		waitTicks(5);
		List<String> labels = onClient(mc -> widgetLabels(mc.screen));
		LOGGER.info("RESULT modmenu screen: {}", labels);
		check(labels.stream().anyMatch(l -> l.startsWith("Frame Blending:")), "mode option missing from config screen");
		check(labels.stream().anyMatch(l -> l.startsWith("Only When Needed:")), "auto option missing from config screen");
		check(labels.stream().anyMatch(l -> l.startsWith("Camera Reprojection:")), "reprojection option missing from config screen");
		onClient(mc -> {
			mc.setScreen(null);
			return null;
		});
		waitTicks(5);
	}

	/** A ring of coloured pillars so camera motion is easy to see. */
	private static void buildArena() {
		String[] colours = {"red", "orange", "yellow", "lime", "cyan", "blue", "purple", "magenta"};
		List<String> commands = new ArrayList<>(List.of("time set noon", "weather clear", "give @p minecraft:diamond_pickaxe"));
		for (int i = 0; i < 16; i++) {
			double a = Math.PI * 2 * i / 16;
			int x = (int) Math.round(Math.cos(a) * 12), z = (int) Math.round(Math.sin(a) * 12);
			commands.add(String.format("execute as @p at @s run fill ~%d ~ ~%d ~%d ~6 ~%d %s_wool", x, z, x, z, colours[i % colours.length]));
		}
		onClient(mc -> {
			MinecraftServer server = mc.getSingleplayerServer();
			server.execute(() -> {
				for (String command : commands) {
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
				}
			});
			return null;
		});
		waitTicks(20);
	}

	private static void lowFpsRun(int fps, boolean reprojection) throws Exception {
		onClient(mc -> {
			mc.options.framerateLimit().set(fps);
			BlendConfig.mode = BlendMode.X2;
			CameraSpin.start(mc, 60f);
			return null;
		});
		waitTicks(60);
		double share = onClient(mc -> FrameBlender.pacingBlendShare());
		int real = onClient(mc -> FrameBlender.realPerSecond);
		int generated = onClient(mc -> FrameBlender.generatedPerSecond);
		LOGGER.info("RESULT low fps {}: real/s={} generated/s={} blendShare={} position={}",
			fps, real, generated, share, onClient(mc -> FrameBlender.pacingPosition()));
		check(generated > fps / 2, "low-fps run should generate frames");
		boolean reprojected = onClient(mc -> FrameBlender.lastFrameReprojected);
		LOGGER.info("RESULT low fps {}: reprojectedLastFrame={}", fps, reprojected);
		check(reprojected == reprojection, "reprojection state should be " + reprojection);
		check(share < 0 || (share > 0.3 && share < 0.7), "low-fps pacing far from even at " + fps + " fps: " + share);
		capture("capture_" + fps + "fps_" + (reprojection ? "reprojecao" : "mistura"), fps * 2);
	}

	private static void capture(String name, int cycles) throws Exception {
		Path dir = Path.of(name);
		Files.createDirectories(dir);
		int[] n = {0};
		onClient(mc -> FrameBlender.captureHook = (blended, realFrame) -> {
			if (n[0] >= cycles) return;
			int k = n[0]++;
			saveTarget(blended, dir.resolve(String.format("seq_%04d.png", k * 2)));
			saveTarget(realFrame, dir.resolve(String.format("seq_%04d.png", k * 2 + 1)));
		});
		waitFor(mc -> n[0] >= cycles, 400);
		onClient(mc -> {
			FrameBlender.captureHook = null;
			CameraSpin.stop();
			return null;
		});
		waitTicks(10); // let the files finish writing
		LOGGER.info("RESULT capture {}: {} cycles saved to {}", name, n[0], dir.toAbsolutePath());
		int same = 0;
		int compared = 0;
		for (int k = 0; k < n[0]; k++) {
			java.awt.image.BufferedImage a = javax.imageio.ImageIO.read(dir.resolve(String.format("seq_%04d.png", k * 2)).toFile());
			java.awt.image.BufferedImage b = javax.imageio.ImageIO.read(dir.resolve(String.format("seq_%04d.png", k * 2 + 1)).toFile());
			if (a == null || b == null) continue;
			compared++;
			boolean equal = a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight();
			for (int y = 0; equal && y < a.getHeight(); y += 2) {
				for (int x = 0; x < a.getWidth(); x += 2) {
					if (a.getRGB(x, y) != b.getRGB(x, y)) {
						equal = false;
						break;
					}
				}
			}
			if (equal) same++;
		}
		LOGGER.info("RESULT capture {}: {} of {} generated frames identical to the real frame", name, same, compared);
		check(compared > 0 && same * 2 < compared, "generated frames are copies of the real frame in " + name);
	}

	/**
	 * Uncapped, the held frame becomes due while the next frame is being drawn, so it is presented
	 * from a checkpoint with one of the game's targets bound. That present must go to the window and
	 * leave the game's frame alone: consecutive real frames of a turning camera must differ.
	 */
	private static void uncappedRun() throws Exception {
		onClient(mc -> {
			mc.options.framerateLimit().set(260);
			BlendConfig.mode = BlendMode.X2;
			CameraSpin.start(mc, 90f);
			FrameBlender.verifyPresents = true;
			return null;
		});
		waitTicks(40);
		long midStart = onClient(mc -> FrameBlender.midFramePresents);
		long verifiedStart = onClient(mc -> FrameBlender.verifiedPresents);
		long mismatchStart = onClient(mc -> FrameBlender.presentMismatches);
		Path dir = Path.of("capture_uncapped_real");
		Files.createDirectories(dir);
		int frames = 30;
		int[] n = {0};
		onClient(mc -> FrameBlender.captureHook = (blended, realFrame) -> {
			if (n[0] >= frames) return;
			saveTarget(realFrame, dir.resolve(String.format("real_%04d.png", n[0]++)));
		});
		waitFor(mc -> n[0] >= frames, 400);
		onClient(mc -> {
			FrameBlender.captureHook = null;
			CameraSpin.stop();
			return null;
		});
		waitTicks(10);
		long mid = onClient(mc -> FrameBlender.midFramePresents) - midStart;
		long verified = onClient(mc -> FrameBlender.verifiedPresents) - verifiedStart;
		long mismatches = onClient(mc -> FrameBlender.presentMismatches) - mismatchStart;
		onClient(mc -> FrameBlender.verifyPresents = false);
		LOGGER.info("RESULT uncapped presents: verified={} wrongInWindow={}", verified, mismatches);
		check(verified > 0 && mismatches == 0, "presented frames did not reach the window (" + mismatches + " of " + verified + ")");
		int same = 0;
		int compared = 0;
		for (int k = 1; k < n[0]; k++) {
			java.awt.image.BufferedImage a = javax.imageio.ImageIO.read(dir.resolve(String.format("real_%04d.png", k - 1)).toFile());
			java.awt.image.BufferedImage b = javax.imageio.ImageIO.read(dir.resolve(String.format("real_%04d.png", k)).toFile());
			if (a == null || b == null) continue;
			compared++;
			if (sameImage(a, b)) same++;
		}
		LOGGER.info("RESULT uncapped: midFramePresents={} consecutiveRealFramesIdentical={} of {}", mid, same, compared);
		check(mid > 0, "uncapped run should present held frames in the middle of the next frame");
		check(compared > 0 && same * 4 < compared, "held-frame presents overwrite the game's frame (consecutive real frames identical)");
	}

	private static boolean sameImage(java.awt.image.BufferedImage a, java.awt.image.BufferedImage b) {
		if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
		for (int y = 0; y < a.getHeight(); y += 2) {
			for (int x = 0; x < a.getWidth(); x += 2) {
				if (a.getRGB(x, y) != b.getRGB(x, y)) return false;
			}
		}
		return true;
	}

	/** Turns on Sodium Extra's FPS counter; by reflection, since its options class moved between versions. */
	private static void showSodiumExtraFps() {
		try {
			Object options = Class.forName("me.flashyreese.mods.sodiumextra.client.SodiumExtraClientMod").getMethod("options").invoke(null);
			Object extra = options.getClass().getField("extraSettings").get(options);
			extra.getClass().getField("showFps").setBoolean(extra, true);
		} catch (ReflectiveOperationException e) {
			LOGGER.warn("Could not turn on the Sodium Extra FPS counter", e);
		}
	}

	private static void saveTarget(com.mojang.blaze3d.pipeline.RenderTarget target, Path file) {
		com.mojang.blaze3d.platform.NativeImage image = net.minecraft.client.Screenshot.takeScreenshot(target);
		net.minecraft.Util.ioPool().execute(() -> {
			try (image) {
				image.writeToFile(file);
			} catch (java.io.IOException e) {
				LOGGER.warn("Could not save {}", file, e);
			}
		});
	}

	/** Returns {blended frames shown, held frames shown, real frames rendered} over 40 ticks. */
	private static long[] measure(BlendMode mode) {
		onClient(mc -> {
			BlendConfig.mode = mode;
			CameraSpin.start(mc, -20f);
			return null;
		});
		waitTicks(5);
		long[] start = onClient(mc -> new long[]{FrameBlender.blendedFramesShown, FrameBlender.heldFramesShown, FrameBlender.realFrames});
		waitTicks(40);
		long[] end = onClient(mc -> new long[]{FrameBlender.blendedFramesShown, FrameBlender.heldFramesShown, FrameBlender.realFrames});
		onClient(mc -> {
			CameraSpin.stop();
			return null;
		});
		return new long[]{end[0] - start[0], end[1] - start[1], end[2] - start[2]};
	}

	private static List<String> widgetLabels(net.minecraft.client.gui.screens.Screen screen) {
		List<String> labels = new ArrayList<>();
		collect(screen.children(), labels);
		return labels;
	}

	private static void collect(List<? extends net.minecraft.client.gui.components.events.GuiEventListener> children, List<String> labels) {
		for (var child : children) {
			if (child instanceof net.minecraft.client.gui.components.AbstractWidget w) {
				labels.add(w.getMessage().getString());
			}
			if (child instanceof net.minecraft.client.gui.components.events.ContainerEventHandler container) {
				collect(container.children(), labels);
			}
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			LOGGER.error("CHECK FAILED: {}", message);
			failures.add(message);
		}
	}

	private static <T> T onClient(Function<Minecraft, T> action) {
		Minecraft mc = Minecraft.getInstance();
		CompletableFuture<T> future = new CompletableFuture<>();
		mc.execute(() -> {
			try {
				future.complete(action.apply(mc));
			} catch (Throwable t) {
				future.completeExceptionally(t);
			}
		});
		return future.join();
	}

	private static void waitTicks(int n) {
		long target = ticks + n;
		while (ticks < target) {
			sleep();
		}
	}

	private static void waitFor(Predicate<Minecraft> condition, int timeoutTicks) {
		long end = ticks + timeoutTicks;
		while (!onClient(condition::test)) {
			if (ticks > end) throw new IllegalStateException("timed out waiting for a condition");
			sleep();
		}
	}

	private static void sleep() {
		try {
			Thread.sleep(10);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
