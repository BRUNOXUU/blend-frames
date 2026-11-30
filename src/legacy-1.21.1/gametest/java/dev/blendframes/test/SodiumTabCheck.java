package dev.blendframes.test;

import java.util.function.BiConsumer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;

/**
 * 1.21 / 1.21.1: the Sodium 0.8 backports have the config API, so the Blend Frames tab must be
 * registered there. With Sodium 0.6 the tab is simply not loaded (and the game must still start).
 */
final class SodiumTabCheck {
	private SodiumTabCheck() {}

	static String run(BiConsumer<Boolean, String> check) {
		var sodium = FabricLoader.getInstance().getModContainer("sodium");
		if (sodium.isEmpty()) return "Sodium not installed";
		Version version = sodium.get().getMetadata().getVersion();
		try {
			if (version.compareTo(Version.parse("0.8.0")) < 0) return "Sodium " + version.getFriendlyString() + " has no config API; tab not loaded";
		} catch (VersionParsingException e) {
			throw new IllegalStateException(e);
		}
		return withConfigApi(check, version.getFriendlyString());
	}

	private static String withConfigApi(BiConsumer<Boolean, String> check, String version) {
		int pages = -1;
		for (var mod : net.caffeinemc.mods.sodium.client.config.ConfigManager.CONFIG.getModOptions()) {
			if (mod.configId().equals("blendframes")) pages = mod.pages().size();
		}
		check.accept(pages > 0, "Blend Frames tab missing from Sodium " + version + " settings");
		check.accept(net.caffeinemc.mods.sodium.client.config.ConfigManager.CONFIG
			.getOption(dev.blendframes.compat.SodiumConfigPage.MODE_OPTION) != null, "Sodium option not registered");
		return "Sodium " + version + ": Blend Frames tab with " + pages + " page(s)";
	}
}
