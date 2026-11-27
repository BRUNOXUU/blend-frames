package dev.blendframes.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.blendframes.BlendConfigScreen;

/** Adds a settings button for Blend Frames in Mod Menu. Only loaded by Mod Menu. */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return BlendConfigScreen::new;
	}
}
