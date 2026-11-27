package dev.blendframes.mixin.compat;

import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import dev.blendframes.FrameBlender;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Appends the generated-frame count to Sodium Extra's "Show FPS" overlay line, e.g.
 * "FPS: 150 | +150 generated (300 total)". Skipped silently when Sodium Extra is absent.
 */
@Pseudo
@Mixin(targets = "me.flashyreese.mods.sodiumextra.client.gui.SodiumExtraHud")
public abstract class SodiumExtraHudMixin {
	// The first List.add in onStartTick is the FPS line (it only runs when "Show FPS" is on).
	@ModifyArg(
		method = "onStartTick",
		at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", ordinal = 0),
		require = 0
	)
	private Object blendframes$appendGenerated(Object line) {
		if (!(line instanceof Component fpsLine) || BlendConfig.mode == BlendMode.OFF || FrameBlender.isBroken()) {
			return line;
		}
		if (!FrameBlender.isActive()) {
			// "Only when needed" is on and the game is keeping up on its own.
			return Component.empty()
				.append(fpsLine)
				.append(Component.translatable("blendframes.hud.auto_idle", Math.round(FrameBlender.monitorRefreshRate())).withStyle(ChatFormatting.GRAY));
		}
		int generated = FrameBlender.generatedPerSecond;
		int total = FrameBlender.realPerSecond + generated;
		return Component.empty()
			.append(fpsLine)
			.append(Component.translatable("blendframes.hud.generated", generated, total).withStyle(ChatFormatting.AQUA));
	}
}
