package dev.blendframes;

import net.minecraft.network.chat.Component;

public enum BlendMode {
	OFF("off"),
	X1_5("x1_5"),
	X2("x2");

	public final String id;

	BlendMode(String id) {
		this.id = id;
	}

	public Component label() {
		return Component.translatable("blendframes.mode." + this.id);
	}

	public static BlendMode byId(String id) {
		for (BlendMode mode : values()) {
			if (mode.id.equals(id)) return mode;
		}
		return OFF;
	}
}
