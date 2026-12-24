package dev.spacecubism.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.cube.SeamLayout;
import dev.spacecubism.LunaBiomeSource;
import dev.spacecubism.LunaRouterAccess;
import dev.spacecubism.LunarMaterialRule;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Swaps the terrain pieces of the vanilla noise generator for the Luna pieces, only when the generator uses the
 * Luna biome source: lunar density, no aquifers or fluid, and the lunar material rule.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class LunaNoiseGeneratorMixin {
	@WrapOperation(
		method = "createNoiseChunk",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;noiseRouter()Lnet/minecraft/world/level/levelgen/NoiseRouter;")
	)
	private NoiseRouter spacecubism$lunaRouter(NoiseGeneratorSettings settings, Operation<NoiseRouter> original) {
		NoiseRouter base = original.call(settings);
		SeamLayout layout = lunaLayout();
		return layout == null ? base : LunaRouterAccess.withLunaDensity(base, layout);
	}

	@WrapOperation(
		method = "createNoiseChunk",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;aquifers()Ljava/util/Optional;")
	)
	private Optional<Aquifer.Config> spacecubism$lunaNoAquifers(NoiseGeneratorSettings settings, Operation<Optional<Aquifer.Config>> original) {
		return lunaLayout() == null ? original.call(settings) : Optional.empty();
	}

	@WrapOperation(
		method = "createNoiseChunk",
		at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;")
	)
	private Object spacecubism$lunaNoFluid(Supplier<?> supplier, Operation<Object> original) {
		if (lunaLayout() == null) {
			return original.call(supplier);
		}
		BlockState air = Blocks.AIR.defaultBlockState();
		return (Aquifer.FluidPicker) (x, y, z) -> new Aquifer.FluidStatus(Integer.MIN_VALUE, air);
	}

	@WrapOperation(
		method = "buildTerrain(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/blending/Blender;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/server/level/WorldGenRegion;Ljava/util/Set;Lnet/minecraft/world/level/levelgen/NoiseSettings;)Lnet/minecraft/world/level/chunk/ChunkAccess;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;materialRule()Lnet/minecraft/core/Holder;")
	)
	private Holder<MaterialRule> spacecubism$lunaRule(NoiseGeneratorSettings settings, Operation<Holder<MaterialRule>> original) {
		SeamLayout layout = lunaLayout();
		if (layout == null) {
			return original.call(settings);
		}
		return Holder.direct(new LunarMaterialRule(layout));
	}

	private SeamLayout lunaLayout() {
		NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) (Object) this;
		if (!(generator.getBiomeSource() instanceof LunaBiomeSource)) {
			return null;
		}
		return SeamLayout.of(generator);
	}
}
