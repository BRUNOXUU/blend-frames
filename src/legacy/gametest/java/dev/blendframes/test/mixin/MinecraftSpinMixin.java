package dev.blendframes.test.mixin;

import dev.blendframes.test.CameraSpin;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft 1.21.11: moves the test camera right before each frame is rendered. */
@Mixin(Minecraft.class)
public abstract class MinecraftSpinMixin {
	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"))
	private void blendframesTest$spin(boolean advanceGameTime, CallbackInfo ci) {
		CameraSpin.apply((Minecraft) (Object) this);
	}
}
