package dev.spacecubism;

import com.mojang.serialization.MapCodec;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.SeamLayout;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.generator.ConstantFunction;

/**
 * Terrain density of Luna in Cube storage coordinates. The ground is the lunar heightfield above the rounded
 * cube surface, so every face wraps over the edges and craters cross the seams. Positive means solid.
 * <p>
 * The seam rewrite of Cubism passes this function through unchanged, so it converts storage positions itself.
 */
public record LunarDensityFunction(SeamLayout layout, LunarTerrain terrain) implements DensityFunction {
	public LunarDensityFunction(SeamLayout layout) {
		this(layout, new LunarTerrain(layout));
	}

	/** Slope of the density near the surface, per block of height difference. */
	private static final float STEEPNESS = 0.35F;

	@Override
	public DensitySampler compileSampler(CompileContext context) {
		SeamLayout layout = this.layout;
		LunarTerrain terrain = this.terrain;
		int radius = layout.radius;
		int rounding = layout.edgeRounding();
		return new DensitySampler() {
			@Override
			public float sampleValue(SamplerContext context, int x, int y, int z) {
				int[] cube = new int[3];
				layout.toCube(layout.faceIndexAt(x), x, y, z, cube);
				double d = CubePlanetMath.roundedCubeDistance(cube[0], cube[1] - layout.centerY, cube[2], radius, rounding);
				double[] surface = new double[3];
				layout.surfacePoint(x, z, surface);
				float height = terrain.height(surface);
				return (float) Math.clamp((height - d) * STEEPNESS, -1.0, 1.0);
			}

			@Override
			public void sampleVolume(SamplerContext context, DensityBuffer buffer, DensityVolume volume) {
				int[] cube = new int[3];
				double[] surface = new double[3];
				LunarTerrain.Sample scratch = new LunarTerrain.Sample();
				int index = 0;
				for (int xi = 0; xi < volume.sizeX(); xi++) {
					int x = volume.blockX(xi);
					int face = layout.faceIndexAt(x);
					for (int zi = 0; zi < volume.sizeZ(); zi++) {
						int z = volume.blockZ(zi);
						layout.surfacePoint(x, z, surface);
						float height = terrain.height(surface, scratch);
						for (int yi = 0; yi < volume.sizeY(); yi++) {
							int y = volume.blockY(yi);
							layout.toCube(face, x, y, z, cube);
							double d = CubePlanetMath.roundedCubeDistance(cube[0], cube[1] - layout.centerY, cube[2], radius, rounding);
							buffer.set(index++, (float) Math.clamp((height - d) * STEEPNESS, -1.0, 1.0));
						}
					}
				}
			}
		};
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		return this;
	}

	@Override
	public Interval range() {
		return Interval.of(-1.0F, 1.0F);
	}

	@Override
	public int domainAxes() {
		return DensityFunction.ALL_AXES;
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		// Built in code only: never written to a data pack.
		return ConstantFunction.CODEC;
	}
}
