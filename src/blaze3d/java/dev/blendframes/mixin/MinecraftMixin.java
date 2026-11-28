package dev.blendframes.mixin;

import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuSurface;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.blendframes.FrameBlender;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 26.1 / 26.2 version of src/main/java's MinecraftMixin: GameRenderer.render takes (DeltaTracker, boolean).
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow @Final private GpuSurface windowSurface;


	// Pacing checkpoints in the gap between frames: game ticks, scheduled tasks, frame start.
	@Inject(
		method = "runTick",
		at = {
			@At("HEAD"),
			@At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V", shift = At.Shift.AFTER),
			@At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;tick()V", shift = At.Shift.AFTER),
			@At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;renderFrame(Z)V")
		}
	)
	private void blendframes$checkpointBetweenFrames(boolean advanceGameTime, CallbackInfo ci) {
		FrameBlender.checkpoint();
	}

	@Inject(
		method = "renderFrame",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V")
	)
	private void blendframes$splitLimiterWait(boolean advanceGameTime, CallbackInfo ci) {
		int limit = ((Minecraft) (Object) this).gameRenderer.gameRenderState().framerateLimit;
		if (limit > 0 && limit < 260) {
			FrameBlender.beforeFrameLimiter(FramerateLimiterAccessor.blendframes$lastFrameTime() + 1_000_000_000L / limit);
		}
	}

	@Inject(
		method = "renderFrame",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V")
	)
	private void blendframes$checkpointBeforeRender(boolean advanceGameTime, CallbackInfo ci) {
		FrameBlender.checkpoint();
	}

	@Redirect(
		method = "renderFrame",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/GpuSurface;blitFromTexture(Lcom/mojang/blaze3d/systems/CommandEncoder;Lcom/mojang/blaze3d/textures/GpuTextureView;)V"
		)
	)
	private void blendframes$blit(GpuSurface surface, CommandEncoder encoder, GpuTextureView texture) {
		FrameBlender.blitToSurface(surface, encoder, texture);
	}
}
