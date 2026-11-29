package dev.blendframes.test;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** Version-specific parts of the self-test, 1.21.2 / 1.21.3 version. */
final class SelfTestWorld {
	private SelfTestWorld() {}

	static void create(Minecraft mc, String name, long seed) {
		LevelSettings settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
			new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures()), WorldDataConfiguration.DEFAULT);
		mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(seed, false, false),
			registries -> WorldPresets.createNormalWorldDimensions(registries), new net.minecraft.client.gui.screens.TitleScreen());
	}

	static Screen videoSettings(Minecraft mc) {
		return new VideoSettingsScreen(null, mc, mc.options);
	}
}
