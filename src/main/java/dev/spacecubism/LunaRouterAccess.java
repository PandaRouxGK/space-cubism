package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
import net.minecraft.world.level.levelgen.NoiseRouter;

/** Noise router of the Moon: the overworld climate fields, and the lunar density as terrain. */
public final class LunaRouterAccess {
	private LunaRouterAccess() {}

	public static NoiseRouter withLunaDensity(NoiseRouter base, SeamLayout layout) {
		return new NoiseRouter(
			base.temperature(), base.vegetation(), base.continents(), base.erosion(), base.depth(), base.ridges(),
			base.chunkSurfaceLevel(), new LunarDensityFunction(layout)
		);
	}
}
