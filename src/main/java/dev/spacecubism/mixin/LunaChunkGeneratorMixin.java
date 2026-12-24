package dev.spacecubism.mixin;

import dev.cubism.cube.SeamLayout;
import dev.cubism.mixin.worldgen.RandomStateAccessor;
import dev.spacecubism.LunaBiomeSource;
import dev.spacecubism.LunarDensityFunction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives the Luna level its own terrain without touching Cubism: the cube generator settings and seams stay the
 * same, and only the density function of this level changes. The Luna level is recognised by its biome source.
 */
@Mixin(ChunkGenerator.class)
public abstract class LunaChunkGeneratorMixin {
	@Inject(method = "createState", at = @At("TAIL"))
	private void spacecubism$lunaRouter(
		HolderLookup<ResourceKey<StructureSet>> structureSets,
		RandomState randomState,
		long seed,
		CallbackInfoReturnable<ChunkGeneratorStructureState> cir
	) {
		if (!((Object) this instanceof NoiseBasedChunkGenerator generator) || !(generator.getBiomeSource() instanceof LunaBiomeSource)) {
			return;
		}
		SeamLayout layout = SeamLayout.of(generator);
		if (layout == null) {
			return;
		}
		RandomStateAccessor accessor = (RandomStateAccessor) (Object) randomState;
		NoiseRouter base = accessor.cubism$getRouter();
		accessor.cubism$setRouter(withLunaDensity(base, layout));
	}

	static NoiseRouter withLunaDensity(NoiseRouter base, SeamLayout layout) {
		return new NoiseRouter(
			base.temperature(), base.vegetation(), base.continents(), base.erosion(), base.depth(), base.ridges(),
			base.chunkSurfaceLevel(), new LunarDensityFunction(layout)
		);
	}
}
