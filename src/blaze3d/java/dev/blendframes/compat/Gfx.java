package dev.blendframes.compat;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import org.jspecify.annotations.Nullable;

/**
 * The few render calls that differ between Minecraft versions: this is the 26.1 / 26.2
 * (com.mojang.blaze3d) version of src/main/java's Gfx.
 */
public final class Gfx {
	private Gfx() {}

	public static BindGroupLayout.Builder samplers(BindGroupLayout.Builder builder, String... names) {
		for (String name : names) builder = builder.withSampler(name);
		return builder;
	}

	/** Non-null when the pipeline's shader compiled; the device caches compiled pipelines. */
	public static @Nullable Object compile(RenderPipeline pipeline) {
		CompiledRenderPipeline compiled = RenderSystem.getDevice().precompilePipeline(pipeline);
		return compiled != null && compiled.isValid() ? compiled : null;
	}

	public static void setPipeline(RenderPass pass, RenderPipeline pipeline, Object compiled) {
		pass.setPipeline(pipeline);
	}

	public static void bindSampler(RenderPass pass, String name, GpuTextureView view, GpuSampler sampler) {
		pass.bindTexture(name, view, sampler);
	}

	public static TextureTarget colorTarget(String name, int width, int height) {
		return new TextureTarget(name, width, height, false, GpuFormat.RGBA8_UNORM);
	}

	public static TextureTarget colorDepthTarget(String name, int width, int height) {
		return new TextureTarget(name, width, height, true, GpuFormat.RGBA8_UNORM);
	}
}
