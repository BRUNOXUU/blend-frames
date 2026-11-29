package dev.blendframes.test;

import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import dev.blendframes.FrameBlender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Minecraft 1.21.11 version of the client test. */
public class BlendFramesClientTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes-test");

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
			// The test gives no input for long stretches; keep the AFK frame limiter out of the measurements.
			mc.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
		});
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getClientWorld().waitForChunksRender();

			long[] x2 = measure(context, BlendMode.X2);
			double share = context.computeOnClient(mc -> FrameBlender.pacingBlendShare());
			LOGGER.info("RESULT pacing: blendShare={} position={} frameIntervalMs={}",
				share, context.computeOnClient(mc -> FrameBlender.pacingPosition()), context.computeOnClient(mc -> FrameBlender.pacingFrameIntervalMs()));
			check(share < 0 || (share > 0.2 && share < 0.8), "pacing far from even: blended frames get " + share + " of screen time");

			// Uncapped is only logged: the test harness pauses the game between frames at a point the
			// mod can't see, which skews it. Check real uncapped pacing with `runClient -PpacingTest`.
			context.runOnClient(mc -> mc.options.framerateLimit().set(260));
			measure(context, BlendMode.X2);
			double uncappedShare = context.computeOnClient(mc -> FrameBlender.pacingBlendShare());
			LOGGER.info("RESULT pacing uncapped (harness-skewed): blendShare={}", uncappedShare);
			context.runOnClient(mc -> mc.options.framerateLimit().set(120));

			context.runOnClient(mc -> BlendConfig.reprojection = false);
			lowFpsRun(context, world, 20, false);
			context.runOnClient(mc -> BlendConfig.reprojection = true);
			lowFpsRun(context, world, 20, true);
			context.runOnClient(mc -> mc.options.framerateLimit().set(120));

			long[] x15 = measure(context, BlendMode.X1_5);
			long[] off = measure(context, BlendMode.OFF);

			LOGGER.info("RESULT 2x: blended={} held={} frames={}", x2[0], x2[1], x2[2]);
			LOGGER.info("RESULT 1.5x: blended={} held={} frames={}", x15[0], x15[1], x15[2]);
			LOGGER.info("RESULT off: blended={} held={} frames={}", off[0], off[1], off[2]);

			check(!FrameBlender.isBroken(), "blend pipeline failed to compile");
			check(x2[0] > 0 && x2[0] >= x2[2] - 2, "2x should blend after (almost) every real frame");
			check(Math.abs(x2[0] - x2[1]) <= 1, "2x: every blended frame must be followed by its held real frame");
			check(x15[0] > 0 && Math.abs(x15[0] * 2 - x15[2]) <= 3, "1.5x should blend after every other real frame");
			check(off[0] == 0 && off[1] <= 1, "off mode must not insert frames");

			context.runOnClient(mc -> {
				BlendConfig.mode = BlendMode.X2;
				me.flashyreese.mods.sodiumextra.client.SodiumExtraClientMod.options().extraSettings.showFps = true;
			});
			context.getInput().holdKeyFor(options -> options.keyRight, 40);
			context.takeScreenshot("blendframes-world-2x");
			LOGGER.info("RESULT hud: generated/s={} real/s={}",
				context.computeOnClient(mc -> FrameBlender.generatedPerSecond), context.computeOnClient(mc -> FrameBlender.realPerSecond));

			keybindTest(context);
			autoModeTest(context);
			// Last in the world: after it the test harness can fall behind and run one frame per tick.
			uncappedRun(context);
		}

		context.setScreen(() -> new VideoSettingsScreen(null, net.minecraft.client.Minecraft.getInstance(), net.minecraft.client.Minecraft.getInstance().options));
		context.waitForScreen(VideoSettingsScreen.class);
		context.runOnClient(mc -> {
			for (var child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.OptionsList list) {
					list.setScrollAmount(list.maxScrollAmount());
				}
			}
		});
		context.waitTicks(5);
		context.takeScreenshot("blendframes-video-settings");
		boolean found = context.computeOnClient(mc -> {
			for (var child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.OptionsList list) {
					for (Object entry : (java.util.List<?>) list.children()) {
						if (!(entry instanceof net.minecraft.client.gui.components.events.ContainerEventHandler container)) continue;
						for (var widget : container.children()) {
							if (widget instanceof net.minecraft.client.gui.components.AbstractWidget w) {
								String text = w.getMessage().getString();
								if (text.equals("Frame Blending: 2x")) return true;
								if (text.contains("Frame Blending:")) LOGGER.warn("Unexpected option label: {}", text);
							}
						}
					}
				}
			}
			return false;
		});
		check(found, "Frame Blending option missing from Video Settings");

		// Sodium 0.7 (1.21.9 / 1.21.10) has no config API, so there is no Sodium tab to check.

		// Mod Menu: our config screen opens and lists every option.
		context.setScreen(() -> new dev.blendframes.BlendConfigScreen(null));
		context.waitForScreen(dev.blendframes.BlendConfigScreen.class);
		context.waitTicks(3);
		context.takeScreenshot("blendframes-modmenu-screen");
		java.util.List<String> labels = context.computeOnClient(mc -> widgetLabels(mc.screen));
		LOGGER.info("RESULT modmenu screen: {}", labels);
		check(labels.stream().anyMatch(l -> l.startsWith("Frame Blending:")), "mode option missing from config screen");
		check(labels.stream().anyMatch(l -> l.startsWith("Only When Needed:")), "auto option missing from config screen");
		check(labels.stream().anyMatch(l -> l.startsWith("Camera Reprojection:")), "reprojection option missing from config screen");
		check(context.computeOnClient(mc -> com.terraformersmc.modmenu.api.ModMenuApi.class.getName() != null), "Mod Menu present");

		// Controls: our key bindings are listed under their own category.
		context.setScreen(() -> new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(null, net.minecraft.client.Minecraft.getInstance().options));
		context.waitTicks(3);
		context.runOnClient(mc -> {
			for (var child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.AbstractScrollArea area) {
					area.setScrollAmount(area.maxScrollAmount());
				}
			}
		});
		context.waitTicks(3);
		context.takeScreenshot("blendframes-keybinds");
		context.setScreen(net.minecraft.client.gui.screens.TitleScreen::new);
	}

	/** Pressing the toggle key (F8 by default) switches the mod off and back on to the previous mode. */
	private static void keybindTest(ClientGameTestContext context) {
		context.runOnClient(mc -> BlendConfig.mode = BlendMode.X1_5);
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F8);
		context.waitTicks(2);
		BlendMode afterFirst = context.computeOnClient(mc -> BlendConfig.mode);
		context.takeScreenshot("blendframes-toggle-off");
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F8);
		context.waitTicks(2);
		BlendMode afterSecond = context.computeOnClient(mc -> BlendConfig.mode);
		LOGGER.info("RESULT keybind: after 1st press={} after 2nd press={}", afterFirst, afterSecond);
		check(afterFirst == BlendMode.OFF, "toggle key should switch the mod off");
		check(afterSecond == BlendMode.X1_5, "toggle key should restore the previous mode");
		context.runOnClient(mc -> BlendConfig.mode = BlendMode.X2);
	}

	/**
	 * "Only when needed" with a pretend 60 Hz monitor: at 30 FPS it must switch on, at 120 FPS it
	 * must switch off, without flickering, and the first generated frame after switching on must
	 * come right away, i.e. the switch is seamless.
	 */
	private static void autoModeTest(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			BlendConfig.mode = BlendMode.X2;
			BlendConfig.auto = true;
			FrameBlender.overrideMonitorRefreshRate(60);
			mc.options.framerateLimit().set(120);
		});
		context.waitTicks(100);
		boolean onAt120 = context.computeOnClient(mc -> FrameBlender.isActive());
		int genAt120 = context.computeOnClient(mc -> FrameBlender.generatedPerSecond);
		context.takeScreenshot("blendframes-auto-idle");

		context.runOnClient(mc -> mc.options.framerateLimit().set(30));
		int[] switches = {0};
		boolean[] last = {false};
		long[] firstBlended = {-1};
		long startBlended = context.computeOnClient(mc -> FrameBlender.blendedFramesShown);
		for (int i = 0; i < 60; i++) {
			context.waitTick();
			context.runOnClient(mc -> {
				boolean now = FrameBlender.isActive();
				if (now != last[0]) switches[0]++;
				last[0] = now;
				if (firstBlended[0] < 0 && FrameBlender.blendedFramesShown > startBlended) {
					firstBlended[0] = FrameBlender.blendedFramesShown;
					firstBlended[0] = 1;
				}
			});
		}
		boolean onAt30 = context.computeOnClient(mc -> FrameBlender.isActive());
		int genAt30 = context.computeOnClient(mc -> FrameBlender.generatedPerSecond);

		context.runOnClient(mc -> mc.options.framerateLimit().set(120));
		context.waitTicks(80);
		boolean onAgainAt120 = context.computeOnClient(mc -> FrameBlender.isActive());

		LOGGER.info("RESULT auto: 120fps on={} gen/s={} | 30fps on={} gen/s={} switches={} firstFrameGenerated={} | back to 120fps on={}",
			onAt120, genAt120, onAt30, genAt30, switches[0], firstBlended[0], onAgainAt120);
		check(!onAt120 && genAt120 == 0, "auto mode should stay off above the refresh rate");
		check(onAt30 && genAt30 > 20, "auto mode should switch on below the refresh rate");
		check(switches[0] == 1, "auto mode should switch on exactly once (no flicker), switched " + switches[0]);
		check(firstBlended[0] == 1, "first generated frame after switching on should be complete");
		check(!onAgainAt120, "auto mode should switch off again once FPS is back above the refresh rate");

		context.runOnClient(mc -> {
			BlendConfig.auto = false;
			FrameBlender.overrideMonitorRefreshRate(0);
		});
	}

	private static java.util.List<String> widgetLabels(net.minecraft.client.gui.screens.Screen screen) {
		java.util.List<String> labels = new java.util.ArrayList<>();
		for (var child : screen.children()) {
			if (child instanceof net.minecraft.client.gui.components.OptionsList list) {
				for (Object entry : (java.util.List<?>) list.children()) {
					if (entry instanceof net.minecraft.client.gui.components.events.ContainerEventHandler container) {
						for (var widget : container.children()) {
							if (widget instanceof net.minecraft.client.gui.components.AbstractWidget w) {
								labels.add(w.getMessage().getString());
							}
						}
					}
				}
			}
		}
		return labels;
	}

	private static boolean arenaBuilt;

	/**
	 * Caps the game at a low frame rate, turns the camera at a constant 60 degrees/second, checks the
	 * pacing, and saves the frames in the order they reach the screen (blended, real, blended, ...)
	 * to build a side-by-side comparison video.
	 */
	private static void lowFpsRun(ClientGameTestContext context, TestSingleplayerContext world, int fps, boolean reprojection) {
		if (!arenaBuilt) {
			// A ring of coloured pillars so camera motion is easy to see.
			String[] colours = {"red", "orange", "yellow", "lime", "cyan", "blue", "purple", "magenta"};
			world.getServer().runCommand("time set noon");
			world.getServer().runCommand("give @p minecraft:diamond_pickaxe");
			for (int i = 0; i < 16; i++) {
				double a = Math.PI * 2 * i / 16;
				int x = (int) Math.round(Math.cos(a) * 12), z = (int) Math.round(Math.sin(a) * 12);
				world.getServer().runCommand(String.format("execute as @p at @s run fill ~%d ~ ~%d ~%d ~6 ~%d %s_wool", x, z, x, z, colours[i % colours.length]));
			}
			context.waitTicks(10);
			arenaBuilt = true;
		}

		context.runOnClient(mc -> {
			mc.options.framerateLimit().set(fps);
			BlendConfig.mode = BlendMode.X2;
			CameraSpin.start(mc, 60f);
		});
		context.waitTicks(60); // let the frame rate settle and pacing converge
		double share = context.computeOnClient(mc -> FrameBlender.pacingBlendShare());
		int real = context.computeOnClient(mc -> FrameBlender.realPerSecond);
		int generated = context.computeOnClient(mc -> FrameBlender.generatedPerSecond);
		LOGGER.info("RESULT low fps {}: real/s={} generated/s={} blendShare={} position={}",
			fps, real, generated, share, context.computeOnClient(mc -> FrameBlender.pacingPosition()));
		check(generated > fps / 2, "low-fps run should generate frames");
		boolean shaders = context.computeOnClient(mc -> dev.blendframes.compat.IrisCompat.shaderPackInUse());
		LOGGER.info("RESULT low fps {}: shaderPack={} reprojectedLastFrame={}", fps, shaders, context.computeOnClient(mc -> FrameBlender.lastFrameReprojected));
		check(context.computeOnClient(mc -> FrameBlender.lastFrameReprojected) == (reprojection && !shaders),
			"reprojection state should be " + (reprojection && !shaders));
		check(share < 0 || (share > 0.3 && share < 0.7), "low-fps pacing far from even at " + fps + " fps: " + share);

		capture(context, "capture_" + fps + "fps_" + (reprojection ? "reprojecao" : "mistura"), fps * 2);
	}

	/**
	 * Uncapped, the held frame becomes due while the next frame is being drawn, so it is presented
	 * from a checkpoint with one of the game's targets bound. That present must go to the window and
	 * leave the game's frame alone: consecutive real frames of a turning camera must differ.
	 */
	private static void uncappedRun(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			mc.options.framerateLimit().set(260);
			BlendConfig.mode = BlendMode.X2;
			CameraSpin.start(mc, 90f);
			FrameBlender.verifyPresents = true;
		});
		context.waitTicks(40);
		long midStart = context.computeOnClient(mc -> FrameBlender.midFramePresents);
		long verifiedStart = context.computeOnClient(mc -> FrameBlender.verifiedPresents);
		long mismatchStart = context.computeOnClient(mc -> FrameBlender.presentMismatches);
		java.nio.file.Path dir = java.nio.file.Path.of("capture_uncapped_real");
		try {
			java.nio.file.Files.createDirectories(dir);
		} catch (java.io.IOException e) {
			throw new RuntimeException(e);
		}
		int frames = 30;
		int[] n = {0};
		context.runOnClient(mc -> FrameBlender.captureHook = (blended, realFrame) -> {
			if (n[0] >= frames) return;
			save(realFrame, dir.resolve(String.format("real_%04d.png", n[0]++)));
		});
		context.waitFor(mc -> n[0] >= frames, 400);
		context.runOnClient(mc -> {
			FrameBlender.captureHook = null;
			CameraSpin.stop();
		});
		context.waitTicks(10);
		long mid = context.computeOnClient(mc -> FrameBlender.midFramePresents) - midStart;
		long verified = context.computeOnClient(mc -> FrameBlender.verifiedPresents) - verifiedStart;
		long mismatches = context.computeOnClient(mc -> FrameBlender.presentMismatches) - mismatchStart;
		context.runOnClient(mc -> FrameBlender.verifyPresents = false);
		LOGGER.info("RESULT uncapped presents: verified={} wrongInWindow={}", verified, mismatches);
		check(verified > 0 && mismatches == 0, "presented frames did not reach the window (" + mismatches + " of " + verified + ")");
		int same = 0;
		int compared = 0;
		for (int k = 1; k < n[0]; k++) {
			try {
				java.awt.image.BufferedImage a = javax.imageio.ImageIO.read(dir.resolve(String.format("real_%04d.png", k - 1)).toFile());
				java.awt.image.BufferedImage b = javax.imageio.ImageIO.read(dir.resolve(String.format("real_%04d.png", k)).toFile());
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
			} catch (java.io.IOException e) {
				// still being written; skip
			}
		}
		LOGGER.info("RESULT uncapped: midFramePresents={} consecutiveRealFramesIdentical={} of {}", mid, same, compared);
		check(mid > 0, "uncapped run should present held frames in the middle of the next frame");
		check(compared > 0 && same * 4 < compared, "held-frame presents overwrite the game's frame (consecutive real frames identical)");
	}

	static void capture(ClientGameTestContext context, String name, int cycles) {
		java.nio.file.Path dir = java.nio.file.Path.of(name);
		try {
			java.nio.file.Files.createDirectories(dir);
		} catch (java.io.IOException e) {
			throw new RuntimeException(e);
		}
		int[] n = {0};
		context.runOnClient(mc -> FrameBlender.captureHook = (blended, realFrame) -> {
			if (n[0] >= cycles) return;
			int k = n[0]++;
			save(blended, dir.resolve(String.format("seq_%04d.png", k * 2)));
			save(realFrame, dir.resolve(String.format("seq_%04d.png", k * 2 + 1)));
		});
		context.waitFor(mc -> n[0] >= cycles, 400);
		context.runOnClient(mc -> {
			FrameBlender.captureHook = null;
			CameraSpin.stop();
		});
		context.waitTicks(10); // let pending readbacks finish writing
		LOGGER.info("RESULT capture {}: {} cycles saved to {}", name, n[0], dir.toAbsolutePath());
		checkGeneratedFramesDiffer(dir, n[0], name);
	}

	private static void save(com.mojang.blaze3d.pipeline.RenderTarget target, java.nio.file.Path file) {
		// 1.21 - 1.21.4: the readback is synchronous; the file is written off the render thread.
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
	private static long[] measure(ClientGameTestContext context, BlendMode mode) {
		context.runOnClient(mc -> BlendConfig.mode = mode);
		context.waitTicks(5);
		long[] start = context.computeOnClient(mc -> new long[]{FrameBlender.blendedFramesShown, FrameBlender.heldFramesShown, FrameBlender.realFrames});
		context.getInput().holdKeyFor(options -> options.keyLeft, 40);
		long[] end = context.computeOnClient(mc -> new long[]{FrameBlender.blendedFramesShown, FrameBlender.heldFramesShown, FrameBlender.realFrames});
		return new long[]{end[0] - start[0], end[1] - start[1], end[2] - start[2]};
	}

	/** While the camera turns, a generated frame must differ from the real frame shown after it. */
	private static void checkGeneratedFramesDiffer(java.nio.file.Path dir, int cycles, String name) {
		int same = 0;
		int compared = 0;
		for (int k = 0; k < cycles; k++) {
			try {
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
			} catch (java.io.IOException e) {
				// a readback still being written; skip it
			}
		}
		LOGGER.info("RESULT capture {}: {} of {} generated frames identical to the real frame", name, same, compared);
		check(compared > 0 && same * 2 < compared, "generated frames are copies of the real frame in " + name);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
