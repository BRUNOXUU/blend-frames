package dev.blendframes.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Minecraft 1.21.11: the frame limiter lives in RenderSystem and keeps its last time in GLFW seconds. */
@Mixin(RenderSystem.class)
public interface FramerateLimiterAccessor {
	@Accessor("lastDrawTime")
	static double blendframes$lastDrawTime() {
		throw new AssertionError();
	}
}
