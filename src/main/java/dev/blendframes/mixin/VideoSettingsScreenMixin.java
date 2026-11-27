package dev.blendframes.mixin;

import com.mojang.serialization.Codec;
import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import java.util.Arrays;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VideoSettingsScreen.class)
public abstract class VideoSettingsScreenMixin extends OptionsSubScreen {
	private VideoSettingsScreenMixin(Screen lastScreen, Options options, Component title) {
		super(lastScreen, options, title);
	}

	@Inject(method = "addOptions", at = @At("TAIL"))
	private void blendframes$addOption(CallbackInfo ci) {
		if (this.list == null) return;
		this.list.addHeader(Component.translatable("blendframes.header"));
		this.list.addBig(dev.blendframes.BlendOptions.mode());
		this.list.addSmall(dev.blendframes.BlendOptions.auto(), dev.blendframes.BlendOptions.reprojection());
	}
}
