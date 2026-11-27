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

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Shadow @Final private List<PostChain> appliedPostEffects;

	/** World, hand and post effects are done; the depth clear and GUI come next. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V"))
	private void blendframes$snapshotScene(CallbackInfo ci) {
		// With post effects active the hand gets its own depth buffer (see GameRenderer.render3dHud).
		ReprojectionHooks.snapshotScene(this.appliedPostEffects.isEmpty());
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
			target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"
		)
	)
	private Matrix4f blendframes$captureProjection(Matrix4f projection) {
		ReprojectionHooks.onLevelProjection(projection);
		return projection;
	}

	/** The world is complete; the hand and HUD come next. */
	@Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"))
	private void blendframes$snapshotWorld(CallbackInfo ci) {
		ReprojectionHooks.snapshotWorld();
	}
}
