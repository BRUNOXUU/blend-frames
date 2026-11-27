package dev.blendframes.test.mixin;

import dev.blendframes.FrameBlender;
import dev.blendframes.test.PerfProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Dev-only: measures CPU time spent inside the mod's per-frame work (test source set, never shipped). */
@Mixin(value = FrameBlender.class, remap = false)
public abstract class FrameBlenderProbeMixin {
	@Inject(method = "blitToSurface", at = @At("HEAD"))
	private static void probe$blitStart(CallbackInfo ci) {
		PerfProbe.start(PerfProbe.BLIT);
	}

	@Inject(method = "blitToSurface", at = @At("RETURN"))
	private static void probe$blitEnd(CallbackInfo ci) {
		PerfProbe.end(PerfProbe.BLIT);
	}

	@Inject(method = "presentPending", at = @At("HEAD"))
	private static void probe$heldStart(CallbackInfo ci) {
		PerfProbe.start(PerfProbe.HELD);
	}

	@Inject(method = "presentPending", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"))
	private static void probe$swapStart(CallbackInfo ci) {
		PerfProbe.start(PerfProbe.SWAP);
	}

	@Inject(method = "presentPending", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
	private static void probe$swapEnd(CallbackInfo ci) {
		PerfProbe.end(PerfProbe.SWAP);
	}

	@Inject(method = "presentPending", at = @At("RETURN"))
	private static void probe$heldEnd(CallbackInfo ci) {
		PerfProbe.end(PerfProbe.HELD);
	}
}
