package dev.blendframes.test.mixin;

import dev.blendframes.test.CameraSpin;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftSpinMixin {
	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void blendframesTest$spin(boolean advanceGameTime, CallbackInfo ci) {
		dev.blendframes.test.PerfCycle.onFrame((Minecraft) (Object) this);
		CameraSpin.apply((Minecraft) (Object) this);
	}
}
