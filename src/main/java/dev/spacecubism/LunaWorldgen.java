package dev.spacecubism;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Worldgen pieces of the Moon dimension. */
public final class LunaWorldgen {
	private LunaWorldgen() {}

	public static void register() {
		Registry.register(
			BuiltInRegistries.BIOME_SOURCE,
			Identifier.fromNamespaceAndPath(SpaceCubism.MOD_ID, "luna"),
			LunaBiomeSource.CODEC
		);
	}
}
