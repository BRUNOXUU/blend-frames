package dev.blendframes;

import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;

/** Render target creation and resizing, 1.21 / 1.21.1 version (these still take the macOS flag). */
final class Targets {
	private Targets() {}

	static TextureTarget create(int width, int height, boolean depth) {
		return new TextureTarget(width, height, depth, Minecraft.ON_OSX);
	}

	static void resize(TextureTarget target, int width, int height) {
		target.resize(width, height, Minecraft.ON_OSX);
	}
}
