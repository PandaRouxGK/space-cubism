package dev.spacecubism;

import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.SeamLayout;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * Lunar heightfield and surface description, in cube coordinates centered on the cube.
 * <p>
 * The relief is a sum of gentle noise hills, large dark basalt maria (lower and flatter), and impact craters
 * of four sizes. Craters live in a jittered 3D grid projected onto the rounded cube surface, so they wrap over
 * the edges and corners of the planet, and every crater has its own seed. Small craters are bowl shaped with a
 * raised rim and ejecta, large craters get a small central peak. Fresh craters add bright ejecta streaks.
 */
public final class LunarTerrain {
	private static final SimplexNoise RELIEF = new SimplexNoise(RandomSource.create(0x4C554E41L));
	private static final SimplexNoise MASK = new SimplexNoise(RandomSource.create(0x4D415249L));
	private static final SimplexNoise DETAIL = new SimplexNoise(RandomSource.create(0x43524154L));

	/** Cell size of each crater grid, in blocks. */
	private static final double[] CELL = {18.0, 42.0, 96.0, 190.0};
	/** Crater radius range of each grid, in blocks. */
	private static final double[] R_MIN = {2.4, 5.5, 12.0, 26.0};
	private static final double[] R_MAX = {5.6, 11.0, 24.0, 50.0};
	/** Chance that a grid cell carries a crater. */
	private static final double[] CHANCE = {0.62, 0.55, 0.48, 0.40};
	private static final long[] SALT = {0x1111L, 0x2222L, 0x3333L, 0x4444L};
	/** Depth of the bowl and height of the rim, as a share of the crater radius. */
	private static final double DEPTH_FACTOR = 0.33;
	private static final double RIM_FACTOR = 0.125;
	/** Half thickness of the shell of grid cells that carry craters, as a share of the cell size. */
	private static final double SHELL = 0.55;

	/** Result of sampling the surface at one surface point. */
	public static final class Sample {
		public float height;
		public float maria;
		public float ejecta;
		public float regolithDepth;
	}

	private final double radius;
	private final int rounding;
	private final double[] center = new double[3];

	public LunarTerrain(SeamLayout layout) {
		this.radius = layout.radius;
		this.rounding = layout.edgeRounding();
	}

	/** Height offset of the ground above the rounded cube surface, in blocks. */
	public float height(double[] q) {
		return sample(q).height;
	}

	/** Same as {@link #height(double[])}, reusing {@code scratch}. */
	public float height(double[] q, Sample scratch) {
		return sample(q, scratch).height;
	}

	/** Small detail noise, for tone and layer variation on the surface. */
	public static float detail(double x, double y, double z) {
		return DETAIL.get(x, y, z);
	}

	/** Full surface description at a surface point of the rounded cube, in cube coordinates centered on the cube. */
	public Sample sample(double[] q) {
		return sample(q, new Sample());
	}

	/** Same as {@link #sample(double[])}, reusing {@code out}. */
	public Sample sample(double[] q, Sample out) {
		double x = q[0];
		double y = q[1];
		double z = q[2];

		// Maria: one or two broad dark basalt plains per face region, with soft edges.
		double mariaNoise = MASK.get(x * 0.0052 + 13.1, y * 0.0052 - 4.2, z * 0.0052 + 7.7)
			+ 0.45 * MASK.get(x * 0.012 + 3.0, y * 0.012 + 9.1, z * 0.012 - 2.0);
		float maria = smooth((mariaNoise - 0.10) / 0.24);

		// Rolling highland relief, flattened in the maria which sit lower.
		double relief = RELIEF.get(x * 0.010 + 1.7, y * 0.010 - 3.1, z * 0.010 + 5.2) * 5.0
			+ RELIEF.get(x * 0.028 - 8.3, y * 0.028 + 2.4, z * 0.028 + 1.1) * 2.4
			+ DETAIL.get(x * 0.070 + 4.2, y * 0.070 - 1.3, z * 0.070 + 6.4) * 0.8;
		double mariaFloor = -11.0 + DETAIL.get(x * 0.020 + 11.0, y * 0.020 + 3.0, z * 0.020 - 5.0) * 1.3;
		double h = relief * (1.0 - 0.90 * maria) + maria * mariaFloor;

		double crater = 0.0;
		float ejecta = 0.0F;
		for (int tier = 0; tier < CELL.length; tier++) {
			double cell = CELL[tier];
			int minX = (int) Math.floor(x / cell);
			int minY = (int) Math.floor(y / cell);
			int minZ = (int) Math.floor(z / cell);
			for (int ix = minX - 1; ix <= minX + 1; ix++) {
				for (int iy = minY - 1; iy <= minY + 1; iy++) {
					for (int iz = minZ - 1; iz <= minZ + 1; iz++) {
						long hash = hash(ix, iy, iz, SALT[tier]);
						double present = unit(hash, 0);
						if (present > CHANCE[tier]) {
							continue;
						}
						double cx = (ix + 0.15 + 0.70 * unit(hash, 1)) * cell;
						double cy = (iy + 0.15 + 0.70 * unit(hash, 2)) * cell;
						double cz = (iz + 0.15 + 0.70 * unit(hash, 3)) * cell;
						if (Math.abs(CubePlanetMath.roundedCubeDistance(cx, cy, cz, this.radius, this.rounding)) > SHELL * cell) {
							continue;
						}
						CubePlanetMath.roundedCubeSurfacePoint(cx, cy, cz, this.radius, this.rounding, this.center);
						double dx = x - this.center[0];
						double dy = y - this.center[1];
						double dz = z - this.center[2];
						double r = R_MIN[tier] + (R_MAX[tier] - R_MIN[tier]) * unit(hash, 4);
						double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
						double t = dist / r;
						if (t >= 2.4) {
							continue;
						}
						double delta;
						if (t < 0.8) {
							delta = -DEPTH_FACTOR * r * (1.0 - sq(t / 0.8));
						} else if (t < 1.0) {
							double k = (t - 0.8) / 0.2;
							delta = -DEPTH_FACTOR * r * (1.0 - sq(t / 0.8)) * (1.0 - k) + RIM_FACTOR * r * k;
						} else {
							double u = (2.4 - t) / 1.4;
							delta = RIM_FACTOR * r * (0.55 * u * u + 0.45 * u * u * u);
						}
						// Large craters have a central peak.
						if (r > 16.0 && t < 0.22) {
							delta += 0.10 * r * (1.0 - sq(t / 0.22));
						}
						// Maria are smoother: small craters are shallower there.
						if (tier == 0) {
							delta *= 1.0 - 0.55 * maria;
						} else if (tier == 1) {
							delta *= 1.0 - 0.25 * maria;
						}
						crater += delta;
						// Fresh craters (about one in four) brighten the rim and ejecta with light material.
						if (unit(hash, 5) > 0.74) {
							double streak = Math.max(0.0, 1.0 - Math.abs(t - 1.35) / 1.15);
							ejecta = Math.max(ejecta, (float) (streak * streak));
						}
					}
				}
			}
		}

		out.height = (float) Math.clamp(h + crater, -42.0, 28.0);
		out.maria = maria;
		out.ejecta = Math.min(1.0F, ejecta);
		double regolith = (3.0 + 3.5 * (0.5 + 0.5 * DETAIL.get(x * 0.05 + 9.0, y * 0.05 - 2.0, z * 0.05 + 4.0)))
			* (1.0 - 0.6 * maria) + 1.2 * maria + 1.5 * out.ejecta;
		out.regolithDepth = (float) regolith;
		return out;
	}

	private static double sq(double v) {
		return v * v;
	}

	private static float smooth(double t) {
		double v = Math.clamp(t, 0.0, 1.0);
		return (float) (v * v * (3.0 - 2.0 * v));
	}

	private static long hash(int x, int y, int z, long salt) {
		long h = salt;
		h ^= x * 0x9E3779B97F4A7C15L;
		h = Long.rotateLeft(h, 23) * 0xBF58476D1CE4E5B9L;
		h ^= y * 0x94D049BB133111EBL;
		h = Long.rotateLeft(h, 29) * 0x94D049BB133111EBL;
		h ^= z * 0xD6E8FEB86659FD93L;
		h ^= h >>> 32;
		h *= 0xD6E8FEB86659FD93L;
		h ^= h >>> 29;
		return h;
	}

	/** One hash value in [0, 1). */
	private static double unit(long hash, int index) {
		long h = hash + index * 0x9E3779B97F4A7C15L;
		h ^= h >>> 30;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 27;
		h *= 0x94D049BB133111EBL;
		h ^= h >>> 31;
		return (h >>> 11) * 0x1.0p-53;
	}
}
