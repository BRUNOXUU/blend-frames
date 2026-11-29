package dev.blendframes.mixin;

import dev.blendframes.FrameBlender;
import dev.blendframes.ReprojectionHooks;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft 1.21.5 version of the GameRenderer hooks. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	/**
	 * World, hand and post effects are done; the depth clear before the GUI comes next. That gap is
	 * also a pacing checkpoint.
	 */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V", ordinal = 0))
	private void blendframes$beforeGui(CallbackInfo ci) {
		// The hand is drawn into the main depth buffer right after it is cleared in renderLevel.
		ReprojectionHooks.snapshotScene(true);
		FrameBlender.checkpoint();
	}

	/** Captures the final level projection matrix (FOV, bobbing, nausea included). */
	@ModifyArg(
		method = "renderLevel",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderSystem;setProjectionMatrix(Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/ProjectionType;)V"
		),
		index = 0
	)
	private Matrix4f blendframes$captureProjection(Matrix4f projection) {
		ReprojectionHooks.onLevelProjection(projection);
		return projection;
	}

	/** The world is complete; the depth clear for the hand comes next. */
	@Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V", ordinal = 0))
	private void blendframes$snapshotWorld(CallbackInfo ci) {
		ReprojectionHooks.snapshotWorld();
	}
}
