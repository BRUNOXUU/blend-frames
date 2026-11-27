package dev.blendframes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** The Blend Frames settings screen, opened from Mod Menu. */
public class BlendConfigScreen extends OptionsSubScreen {
	public BlendConfigScreen(@Nullable Screen parent) {
		super(parent, Minecraft.getInstance().options, Component.translatable("blendframes.screen.title"));
	}

	@Override
	protected void addOptions() {
		if (this.list == null) return;
		this.list.addHeader(Component.translatable("blendframes.header"));
		this.list.addBig(BlendOptions.mode());
		this.list.addSmall(BlendOptions.auto(), BlendOptions.reprojection());
	}
}
