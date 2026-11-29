package dev.blendframes.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.blendframes.FrameBlender;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft 1.21 - 1.21.4 version of the frame loop hooks (everything happens in runTick). */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	// Pacing checkpoints in the gap between frames: game ticks, scheduled tasks, frame start.
	@Inject(
		method = "runTick",
		at = {
			@At("HEAD"),
			@At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V", shift = At.Shift.AFTER),
			@At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;tick()V", shift = At.Shift.AFTER),
			@At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V")
		}
	)
	private void blendframes$checkpointBetweenFrames(boolean advanceGameTime, CallbackInfo ci) {
		FrameBlender.checkpoint();
	}

	/** The end-of-frame blit of the main render target to the window, right before the buffer swap. */
	@Redirect(
		method = "runTick",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V")
	)
	private void blendframes$blit(RenderTarget target, int width, int height) {
		FrameBlender.blitToScreen(target, width, height);
	}

	/** Right before the frame limiter sleeps: the held frame may become due during that sleep. */
	@ModifyArg(
		method = "runTick",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;limitDisplayFPS(I)V")
	)
	private int blendframes$splitLimiterWait(int limit) {
		if (limit > 0 && limit < 260) {
			double endSeconds = FramerateLimiterAccessor.blendframes$lastDrawTime() + 1.0 / limit;
			long endNs = System.nanoTime() + (long) ((endSeconds - GLFW.glfwGetTime()) * 1e9);
			FrameBlender.beforeFrameLimiter(endNs);
		}
		return limit;
	}
}
