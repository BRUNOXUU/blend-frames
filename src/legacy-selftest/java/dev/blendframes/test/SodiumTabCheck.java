package dev.blendframes.test;

import java.util.function.BiConsumer;

/** Sodium settings tab check; these versions have no Sodium with a config API, so nothing to check. */
final class SodiumTabCheck {
	private SodiumTabCheck() {}

	/** Returns a description of what was checked; reports failures through `check`. */
	static String run(BiConsumer<Boolean, String> check) {
		return "no Sodium config API on this version";
	}
}
