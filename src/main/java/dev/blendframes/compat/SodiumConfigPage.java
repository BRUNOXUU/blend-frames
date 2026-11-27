package dev.blendframes.compat;

import dev.blendframes.BlendConfig;
import dev.blendframes.BlendMode;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Adds a "Blend Frames" tab to Sodium's video settings screen. Sodium replaces the vanilla
 * Video Settings screen, so without this the option would be unreachable when Sodium is installed.
 * Only loaded by Sodium through the "sodium:config_api_user" entrypoint.
 */
public class SodiumConfigPage implements ConfigEntryPoint {
	public static final Identifier MODE_OPTION = Identifier.fromNamespaceAndPath("blendframes", "mode");
	public static final Identifier AUTO_OPTION = Identifier.fromNamespaceAndPath("blendframes", "auto");
	public static final Identifier REPROJECTION_OPTION = Identifier.fromNamespaceAndPath("blendframes", "reprojection");

	@Override
	public void registerConfigLate(ConfigBuilder builder) {
		builder.registerOwnModOptions()
			.setIcon(Identifier.fromNamespaceAndPath("blendframes", "textures/icon.png"))
			.addPage(
				builder.createOptionPage()
					.setName(Component.translatable("blendframes.page.general"))
					.addOptionGroup(
						builder.createOptionGroup()
							.setName(Component.translatable("blendframes.header"))
							.addOption(
								builder.createEnumOption(MODE_OPTION, BlendMode.class)
									.setName(Component.translatable("blendframes.option"))
									.setTooltip(Component.translatable("blendframes.option.tooltip"))
									.setElementNameProvider(BlendMode::label)
									.setDefaultValue(BlendMode.X2)
									.setImpact(OptionImpact.LOW)
									.setBinding(value -> BlendConfig.mode = value, () -> BlendConfig.mode)
									.setStorageHandler(BlendConfig::save)
							)
							.addOption(
								builder.createBooleanOption(AUTO_OPTION)
									.setName(Component.translatable("blendframes.auto"))
									.setTooltip(Component.translatable("blendframes.auto.tooltip"))
									.setDefaultValue(false)
									.setImpact(OptionImpact.LOW)
									.setBinding(value -> BlendConfig.auto = value, () -> BlendConfig.auto)
									.setStorageHandler(BlendConfig::save)
							)
							.addOption(
								builder.createBooleanOption(REPROJECTION_OPTION)
									.setName(Component.translatable("blendframes.reprojection"))
									.setTooltip(Component.translatable("blendframes.reprojection.tooltip"))
									.setDefaultValue(true)
									.setImpact(OptionImpact.LOW)
									.setBinding(value -> BlendConfig.reprojection = value, () -> BlendConfig.reprojection)
									.setStorageHandler(BlendConfig::save)
							)
					)
			);
	}
}
