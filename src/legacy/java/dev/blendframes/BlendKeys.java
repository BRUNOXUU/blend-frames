package dev.blendframes;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Key bindings (Minecraft 1.21.11 version), listed under "Blend Frames" in Options > Controls > Key Binds. */
public final class BlendKeys {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("blendframes", "main"));
	private static KeyMapping toggle;
	private static KeyMapping toggleAuto;
	private static BlendMode lastOnMode = BlendMode.X2;

	private BlendKeys() {}

	static void register() {
		toggle = KeyBindingHelper.registerKeyBinding(
			new KeyMapping("key.blendframes.toggle", InputConstants.KEY_F8, CATEGORY));
		toggleAuto = KeyBindingHelper.registerKeyBinding(
			new KeyMapping("key.blendframes.toggle_auto", InputConstants.UNKNOWN.getValue(), CATEGORY));
		ClientTickEvents.END_CLIENT_TICK.register(BlendKeys::tick);
	}

	private static void tick(Minecraft mc) {
		while (toggle.consumeClick()) {
			if (BlendConfig.mode == BlendMode.OFF) {
				BlendConfig.mode = lastOnMode;
			} else {
				lastOnMode = BlendConfig.mode;
				BlendConfig.mode = BlendMode.OFF;
			}
			BlendConfig.save();
			Component state = BlendConfig.mode == BlendMode.OFF
				? Component.translatable("blendframes.toast.off").withStyle(ChatFormatting.RED)
				: Component.translatable("blendframes.toast.on", BlendConfig.mode.label()).withStyle(ChatFormatting.GREEN);
			mc.gui.setOverlayMessage(Component.translatable("blendframes.toast", state), false);
		}
		while (toggleAuto.consumeClick()) {
			BlendConfig.auto = !BlendConfig.auto;
			BlendConfig.save();
			Component state = Component.translatable(BlendConfig.auto ? "blendframes.toast.auto_on" : "blendframes.toast.auto_off")
				.withStyle(BlendConfig.auto ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
			mc.gui.setOverlayMessage(Component.translatable("blendframes.toast", state), false);
		}
	}
}
