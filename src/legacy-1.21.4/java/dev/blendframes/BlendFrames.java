package dev.blendframes;

import net.fabricmc.api.ClientModInitializer;

public class BlendFrames implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BlendConfig.load();
		BlendKeys.register();
		// 1.21 - 1.21.4: the blend shader is a small OpenGL program of its own, compiled on first use.
	}
}
