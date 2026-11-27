package dev.blendframes.mixin;

import net.minecraft.client.FramerateLimiter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FramerateLimiter.class)
public interface FramerateLimiterAccessor {
	@Accessor("lastFrameTime")
	static long blendframes$lastFrameTime() {
		throw new AssertionError();
	}
}
