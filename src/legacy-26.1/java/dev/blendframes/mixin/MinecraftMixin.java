package dev.blendframes.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.blendframes.FrameBlender;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 26.1 version of the frame loop hooks: the frame is drawn in renderFrame, which still ends
 * with the main render target's blitToScreen (like 1.21.11) but has 26.x's FramerateLimiter.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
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

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"))
	private void blendframes$checkpointBeforeRender(boolean advanceGameTime, CallbackInfo ci) {
		FrameBlender.checkpoint();
	}

	/** The end-of-frame blit of the main render target to the window, right before the buffer swap. */
	@Redirect(
		method = "renderFrame",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V")
	)
	private void blendframes$blit(RenderTarget target) {
		FrameBlender.blitToScreen(target);
	}

	/** Right before the frame limiter sleeps: the held frame may become due during that sleep. */
	@ModifyArg(
		method = "renderFrame",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V")
	)
	private int blendframes$splitLimiterWait(int limit) {
		if (limit > 0 && limit < 260) {
			FrameBlender.beforeFrameLimiter(FramerateLimiterAccessor.blendframes$lastFrameTime() + 1_000_000_000L / limit);
		}
		return limit;
	}
}
