package dev.blendframes;

import com.mojang.serialization.Codec;
import java.util.Arrays;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/** Vanilla-style option widgets for Blend Frames, shared by the Mod Menu screen and Video Settings. */
public final class BlendOptions {
	private BlendOptions() {}

	public static OptionInstance<BlendMode> mode() {
		return new OptionInstance<>(
			"blendframes.option",
			OptionInstance.cachedConstantTooltip(Component.translatable("blendframes.option.tooltip")),
			(caption, value) -> value.label(),
			new OptionInstance.Enum<>(Arrays.asList(BlendMode.values()), Codec.STRING.xmap(BlendMode::byId, m -> m.id)),
			BlendConfig.mode,
			value -> {
				BlendConfig.mode = value;
				BlendConfig.save();
			}
		);
	}

	public static OptionInstance<Boolean> reprojection() {
		return OptionInstance.createBoolean(
			"blendframes.reprojection",
			OptionInstance.cachedConstantTooltip(Component.translatable("blendframes.reprojection.tooltip")),
			BlendConfig.reprojection,
			value -> {
				BlendConfig.reprojection = value;
				BlendConfig.save();
			}
		);
	}

	public static OptionInstance<Boolean> auto() {
		return OptionInstance.createBoolean(
			"blendframes.auto",
			OptionInstance.cachedConstantTooltip(Component.translatable("blendframes.auto.tooltip")),
			BlendConfig.auto,
			value -> {
				BlendConfig.auto = value;
				BlendConfig.save();
			}
		);
	}
}
