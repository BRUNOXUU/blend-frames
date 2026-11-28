package dev.blendframes.mixin;

import dev.blendframes.FrameBlender;
import dev.blendframes.ReprojectionHooks;
import java.util.List;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 26.1 / 26.2 version of src/main/java's GameRendererMixin.
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

	/** World, hand and post effects are done; the depth clear and GUI come next. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V"))
	private void blendframes$snapshotScene(CallbackInfo ci) {
		// Before 26.3 the hand is always drawn into the main depth buffer, post effects or not.
		ReprojectionHooks.snapshotScene(true);
	}

	/** The gap between the world and the GUI is a pacing checkpoint. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
	private void blendframes$beforeGui(CallbackInfo ci) {
		FrameBlender.checkpoint();
	}

	/** Captures the final level projection matrix (FOV, bobbing, nausea included). */
	@ModifyArg(
		method = "renderLevel",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"
		)
	)
	private Matrix4f blendframes$captureProjection(Matrix4f projection) {
		ReprojectionHooks.onLevelProjection(projection);
		return projection;
	}

	/** The world is complete; the depth clear for the hand comes next (26.1 / 26.2 have no render3dHud). */
	@Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V", ordinal = 0))
	private void blendframes$snapshotWorld(CallbackInfo ci) {
		ReprojectionHooks.snapshotWorld();
	}
}
