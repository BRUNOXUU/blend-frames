package dev.blendframes;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.renderer.RenderPipelines;

public class BlendFrames implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BlendConfig.load();
		BlendKeys.register();
		// Registering lets the pipeline be precompiled alongside the vanilla ones on resource load.
		RenderPipelines.register(FrameBlender.PIPELINE);
	}
}
