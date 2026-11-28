package dev.blendframes.test;

import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import dev.blendframes.FrameBlender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dev-only: records frames for the Modrinth comparison GIF in a normal generated world.
 * Runs only with -Dblendframes.showcase=true (./gradlew runClientGameTest -Pshowcase).
 * Frames are saved in screen order (blended, real, blended, ...) to showcase_frames/.
 */
public class ShowcaseCapture implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes-showcase");
	static final boolean ENABLED = Boolean.getBoolean("blendframes.showcase");

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!ENABLED) return;
		context.runOnClient(mc -> mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0));
		String seed = System.getProperty("blendframes.showcaseSeed", "8675309");
		try (TestSingleplayerContext world = context.worldBuilder()
			.setUseConsistentSettings(false)
			.adjustSettings(s -> s.setSeed(seed))
			.create()) {
			world.getServer().runCommand("time set 1500");
			world.getServer().runCommand("weather clear");
			world.getServer().runCommand("gamemode creative @a");

			// Fly to a scenic biome near spawn, then hover a little above the ground.
			String biome = System.getProperty("blendframes.showcaseBiome", "minecraft:cherry_grove");
			BlockPos target = world.getServer().computeOnServer(server -> {
				var level = server.overworld();
				var found = level.findClosestBiome3d(h -> h.unwrapKey().map(k -> k.identifier().toString().equals(biome)).orElse(false),
					BlockPos.containing(0, 80, 0), 4000, 32, 64);
				return found == null ? BlockPos.containing(0, 80, 0) : found.getFirst();
			});
			LOGGER.info("RESULT showcase biome {} at {}", biome, target);
			world.getServer().runCommand("tp @a " + target.getX() + " 200 " + target.getZ());
			context.waitTicks(40);
			int ground = world.getServer().computeOnServer(server ->
				server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, target.getX(), target.getZ()));
			int hover = Integer.getInteger("blendframes.showcaseHover", 6);
			world.getServer().runCommand("tp @a " + target.getX() + " " + (ground + hover) + " " + target.getZ());
			context.runOnClient(mc -> {
				mc.player.getAbilities().flying = true;
				if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle(); // like F1: no HUD or hand
				mc.options.renderDistance().set(10);
			});
			// New terrain still has to generate around us; waitForChunksRender times out here.
			context.waitTicks(Integer.getInteger("blendframes.showcaseLoadTicks", 400));

			int fps = Integer.getInteger("blendframes.showcaseFps", 25);
			float speed = Integer.getInteger("blendframes.showcaseSpeed", 90);
			context.runOnClient(mc -> {
				BlendConfig.reprojection = true;
				BlendConfig.mode = BlendMode.X2;
				mc.options.framerateLimit().set(fps);
				CameraSpin.basePitch = Integer.getInteger("blendframes.showcasePitch", 28);
				CameraSpin.start(mc, speed);
			});
			context.waitTicks(60);
			LOGGER.info("RESULT showcase pacing: real/s={} generated/s={} blendShare={}",
				context.computeOnClient(mc -> FrameBlender.realPerSecond),
				context.computeOnClient(mc -> FrameBlender.generatedPerSecond),
				context.computeOnClient(mc -> FrameBlender.pacingBlendShare()));
			BlendFramesClientTest.capture(context, "showcase_frames", fps * 5);

			if (Boolean.getBoolean("blendframes.showcaseGallery")) gallery(context, speed);
		}
	}

	/** Stills for the Modrinth gallery, in the same scenic spot. */
	private static void gallery(ClientGameTestContext context, float speed) {
		// Generated frame while turning: with reprojection vs plain blending.
		float yaw0 = context.computeOnClient(mc -> mc.player.getYRot());
		for (boolean reproj : new boolean[]{true, false}) {
			context.runOnClient(mc -> {
				BlendConfig.reprojection = reproj;
				mc.options.framerateLimit().set(20);
				mc.player.setYRot(yaw0);
				mc.player.yRotO = yaw0;
				CameraSpin.start(mc, speed * 1.6f);
			});
			context.waitTicks(10);
			BlendFramesClientTest.capture(context, reproj ? "gallery_reprojection" : "gallery_blend", 6);
		}
		context.runOnClient(mc -> {
			BlendConfig.reprojection = true;
			BlendConfig.mode = BlendMode.X2;
			mc.options.framerateLimit().set(60);
			CameraSpin.basePitch = 18;
			CameraSpin.start(mc, 12f);
			if (mc.gui.hud.isHidden()) mc.gui.hud.toggle();
			me.flashyreese.mods.sodiumextra.client.SodiumExtraClientMod.options().extraSettings.showFps = true;
		});
		context.waitTicks(80);
		context.takeScreenshot("gallery-fps-counter");
		context.runOnClient(mc -> me.flashyreese.mods.sodiumextra.client.SodiumExtraClientMod.options().extraSettings.showFps = false);

		var page = context.computeOnClient(mc -> {
			for (var mod : net.caffeinemc.mods.sodium.client.config.ConfigManager.CONFIG.getModOptions()) {
				if (mod.configId().equals("blendframes") && !mod.pages().isEmpty()) return mod.pages().get(0);
			}
			return null;
		});
		context.setScreen(() -> net.caffeinemc.mods.sodium.client.gui.VideoSettingsScreen.createScreen(null,
			(net.caffeinemc.mods.sodium.client.config.structure.OptionPage) page));
		context.waitTicks(10);
		context.takeScreenshot("gallery-sodium-tab");

		context.setScreen(() -> new dev.blendframes.BlendConfigScreen(null));
		context.waitForScreen(dev.blendframes.BlendConfigScreen.class);
		context.waitTicks(10);
		context.takeScreenshot("gallery-modmenu");
		context.setScreen(() -> null);
		context.runOnClient(mc -> CameraSpin.stop());
	}
}
