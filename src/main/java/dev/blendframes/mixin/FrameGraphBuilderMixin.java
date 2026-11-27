package dev.blendframes.mixin;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.blendframes.FrameBlender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Each finished frame-graph pass (sky, terrain, entities, translucency, weather...) is a pacing checkpoint. */
@Mixin(FrameGraphBuilder.class)
public abstract class FrameGraphBuilderMixin {
	@Inject(
		method = "execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V",
		at = @At(value = "INVOKE", target = "Ljava/lang/Runnable;run()V", shift = At.Shift.AFTER)
	)
	private void blendframes$afterPass(GraphicsResourceAllocator allocator, FrameGraphBuilder.Inspector inspector, CallbackInfo ci) {
		FrameBlender.checkpoint();
	}
}
