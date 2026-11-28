package dev.blendframes.compat;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jspecify.annotations.Nullable;

/**
 * The few render calls that differ between Minecraft versions. This is the 26.3 (renderpearl)
 * version; src/blaze3d/java holds the one used for 26.1 and 26.2.
 */
public final class Gfx {
	private Gfx() {}

	public static BindGroupLayout.Builder samplers(BindGroupLayout.Builder builder, String... names) {
		for (String name : names) builder = builder.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER);
		return builder;
	}

	/** The compiled pipeline, or null if its shader failed to compile. */
	public static @Nullable Object compile(RenderPipeline pipeline) {
		return RenderSystem.getCompiledPipelineNullable(pipeline);
	}

	public static void setPipeline(RenderPass pass, RenderPipeline pipeline, Object compiled) {
		pass.setPipeline((CompiledRenderPipeline) compiled);
	}

	public static void bindSampler(RenderPass pass, String name, GpuTextureView view, GpuSampler sampler) {
		pass.setUniform(name, view, sampler);
	}

	public static TextureTarget colorTarget(String name, int width, int height) {
		return new TextureTarget(name, width, height, GpuFormat.RGBA8_UNORM, null);
	}

	public static TextureTarget colorDepthTarget(String name, int width, int height) {
		return new TextureTarget(name, width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
	}
}
