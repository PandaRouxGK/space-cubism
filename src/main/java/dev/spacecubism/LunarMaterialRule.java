package dev.spacecubism;

import com.mojang.serialization.MapCodec;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.SeamLayout;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;

/**
 * Surface and crust blocks of Luna, placed over the lunar density:
 * light gray regolith in the highlands, dark basalt in the maria, brighter fresh ejecta, then stone,
 * deepslate and the bedrock core. There is no water, dirt, grass or ore in the Moon.
 */
public record LunarMaterialRule(SeamLayout layout, LunarTerrain terrain) implements MaterialRule {
	public LunarMaterialRule(SeamLayout layout) {
		this(layout, new LunarTerrain(layout));
	}

	private static final BlockState LIGHT_GRAY = Blocks.ANDESITE.defaultBlockState();
	private static final BlockState GRAY = Blocks.STONE.defaultBlockState();
	private static final BlockState DARK_GRAY = Blocks.TUFF.defaultBlockState();
	private static final BlockState PALE = Blocks.DIORITE.defaultBlockState();
	private static final BlockState BRIGHT = Blocks.CALCITE.defaultBlockState();
	private static final BlockState MARIA = Blocks.SMOOTH_BASALT.defaultBlockState();
	private static final BlockState MARIA_STRIPED = Blocks.BASALT.defaultBlockState();
	private static final BlockState MARIA_DARK = Blocks.BLACKSTONE.defaultBlockState();
	private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
	private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();

	@Override
	public RuleEvaluator compile(MaterialRuleContext context) {
		SeamLayout layout = this.layout;
		LunarTerrain terrain = this.terrain;
		int radius = layout.radius;
		int rounding = layout.edgeRounding();
		int deepslateDepth = layout.deepslateDepth;
		int coreDepth = layout.coreDepth;
		return new Evaluator(layout, terrain, radius, rounding, deepslateDepth, coreDepth);
	}

	/** One evaluator per chunk; caches the column sample because the builder walks a column at a time. */
	private static final class Evaluator implements RuleEvaluator {
		private final SeamLayout layout;
		private final LunarTerrain terrain;
		private final int radius;
		private final int rounding;
		private final int deepslateDepth;
		private final int coreDepth;
		private final LunarTerrain.Sample sample = new LunarTerrain.Sample();
		private final double[] surface = new double[3];
		private final int[] cube = new int[3];
		private int lastX = Integer.MIN_VALUE;
		private int lastZ = Integer.MIN_VALUE;
		private float lastHeight;
		private double lastTone;
		private double lastDetail;

		Evaluator(SeamLayout layout, LunarTerrain terrain, int radius, int rounding, int deepslateDepth, int coreDepth) {
			this.layout = layout;
			this.terrain = terrain;
			this.radius = radius;
			this.rounding = rounding;
			this.deepslateDepth = deepslateDepth;
			this.coreDepth = coreDepth;
		}

		@Override
		public BlockState tryApply(int x, int y, int z) {
			if (x != this.lastX || z != this.lastZ) {
				this.layout.surfacePoint(x, z, this.surface);
				this.terrain.sample(this.surface, this.sample);
				this.lastX = x;
				this.lastZ = z;
				this.lastHeight = this.sample.height;
				double sx = this.surface[0];
				double sy = this.surface[1];
				double sz = this.surface[2];
				this.lastTone = 0.5 + 0.30 * LunarTerrain.detail(sx * 0.035 + 21.0, sy * 0.035 - 7.0, sz * 0.035 + 3.0)
					+ 0.18 * LunarTerrain.detail(sx * 0.11 - 2.0, sy * 0.11 + 5.0, sz * 0.11 + 8.0) + 0.42 * this.sample.ejecta;
				this.lastDetail = LunarTerrain.detail(sx * 0.020 - 5.0, sy * 0.020 + 6.0, sz * 0.020 + 1.0);
			}
			int face = this.layout.faceIndexAt(x);
			this.layout.toCube(face, x, y, z, this.cube);
			double d = CubePlanetMath.roundedCubeDistance(this.cube[0], this.cube[1] - this.layout.centerY, this.cube[2], this.radius, this.rounding);
			double depth = this.lastHeight - d;
			if (depth <= 0.0) {
				// A solid density cell just above the analytic ground: give it the top material.
				return topBlock(this.sample, this.lastTone);
			}
			if (depth > this.coreDepth - 2) {
				return BEDROCK;
			}
			if (depth > this.deepslateDepth) {
				return this.lastDetail > 0.45 ? LIGHT_GRAY : this.lastDetail < -0.40 ? DARK_GRAY : DEEPSLATE;
			}
			if (depth <= this.sample.regolithDepth) {
				if (depth < 1.0) {
					return topBlock(this.sample, this.lastTone);
				}
				return subBlock(this.sample, this.lastTone);
			}
			// Crust stone under the regolith.
			if (this.lastDetail > 0.50) {
				return LIGHT_GRAY;
			}
			if (this.lastDetail < -0.45) {
				return DARK_GRAY;
			}
			if (this.lastDetail > 0.28) {
				return PALE;
			}
			return GRAY;
		}

		private static BlockState topBlock(LunarTerrain.Sample sample, double tone) {
			double t = Math.clamp(tone, 0.0, 1.5);
			if (sample.maria > 0.5) {
				double m = t + 0.18 * (sample.maria - 0.5);
				if (m > 0.86) {
					return MARIA_DARK;
				}
				if (m > 0.68) {
					return MARIA_STRIPED;
				}
				return MARIA;
			}
			if (t > 0.86) {
				return BRIGHT;
			}
			if (t > 0.68) {
				return PALE;
			}
			if (t > 0.46) {
				return LIGHT_GRAY;
			}
			if (t > 0.28) {
				return GRAY;
			}
			return DARK_GRAY;
		}

		private static BlockState subBlock(LunarTerrain.Sample sample, double tone) {
			double t = Math.clamp(tone, 0.0, 1.5);
			if (sample.maria > 0.5) {
				if (t > 0.78) {
					return MARIA_STRIPED;
				}
				return t > 0.40 ? MARIA : DARK_GRAY;
			}
			if (t > 0.72) {
				return PALE;
			}
			if (t > 0.48) {
				return LIGHT_GRAY;
			}
			if (t > 0.28) {
				return GRAY;
			}
			return DARK_GRAY;
		}
	}

	@Override
	public MapCodec<? extends MaterialRule> codec() {
		// Built in code only: never written to a data pack.
		return BlockRule.CODEC;
	}
}
