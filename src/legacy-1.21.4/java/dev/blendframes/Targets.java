package dev.blendframes;

import com.mojang.blaze3d.pipeline.TextureTarget;

/** Render target creation and resizing, whose signatures differ between 1.21.x versions. */
final class Targets {
	private Targets() {}

	static TextureTarget create(int width, int height, boolean depth) {
		return new TextureTarget(width, height, depth);
	}

	static void resize(TextureTarget target, int width, int height) {
		target.resize(width, height);
	}
}
