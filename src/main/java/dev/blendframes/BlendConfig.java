package dev.blendframes;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BlendConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("blendframes");
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("blendframes.properties");

	public static volatile BlendMode mode = BlendMode.X2;
	/** Only generate frames while the real frame rate is below the monitor refresh rate. */
	public static volatile boolean auto = false;
	/** Camera reprojection (rotation only) for the generated frames. */
	public static volatile boolean reprojection = true;

	private BlendConfig() {}

	public static void load() {
		if (!Files.exists(FILE)) {
			save();
			return;
		}
		Properties props = new Properties();
		try (Reader reader = Files.newBufferedReader(FILE)) {
			props.load(reader);
			mode = BlendMode.byId(props.getProperty("mode", BlendMode.X2.id));
			auto = Boolean.parseBoolean(props.getProperty("auto", "false"));
			reprojection = Boolean.parseBoolean(props.getProperty("reprojection", "true"));
		} catch (IOException e) {
			LOGGER.warn("Could not read {}", FILE, e);
		}
	}

	public static void save() {
		Properties props = new Properties();
		props.setProperty("mode", mode.id);
		props.setProperty("auto", Boolean.toString(auto));
		props.setProperty("reprojection", Boolean.toString(reprojection));
		try (Writer writer = Files.newBufferedWriter(FILE)) {
			props.store(writer, "Blend Frames - mode: off, x1_5, x2 | auto, reprojection: true/false");
		} catch (IOException e) {
			LOGGER.warn("Could not write {}", FILE, e);
		}
	}
}
