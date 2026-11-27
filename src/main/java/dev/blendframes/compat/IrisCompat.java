package dev.blendframes.compat;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Asks Iris (if installed) whether a shader pack is active. With a shader pack, Iris draws the
 * hand inside its own pipeline, before the point where Blend Frames copies the world, so the hand
 * can't be kept out of the camera reprojection; reprojection then steps aside and plain frame
 * blending is used. Reflection keeps Iris an optional dependency.
 */
public final class IrisCompat {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes");
	private static boolean resolved;
	private static @Nullable Object api;
	private static @Nullable Method isShaderPackInUse;

	private IrisCompat() {}

	public static boolean shaderPackInUse() {
		if (!resolved) {
			resolved = true;
			if (FabricLoader.getInstance().isModLoaded("iris")) {
				try {
					Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
					api = apiClass.getMethod("getInstance").invoke(null);
					isShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
				} catch (ReflectiveOperationException | RuntimeException e) {
					LOGGER.warn("Could not reach the Iris API; assuming no shader pack", e);
				}
			}
		}
		if (api == null || isShaderPackInUse == null) return false;
		try {
			return (Boolean) isShaderPackInUse.invoke(api);
		} catch (ReflectiveOperationException | RuntimeException e) {
			return false;
		}
	}
}
