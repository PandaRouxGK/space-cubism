package dev.spacecubism;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.NoiseBiomeResolver;

import java.util.stream.Stream;

/**
 * One biome over the whole Moon cube. The marker type lets the generator mixins find the Luna level
 * without a dimension key, since a chunk generator does not know its dimension.
 */
public class LunaBiomeSource extends BiomeSource implements NoiseBiomeResolver {
	public static final MapCodec<LunaBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
		Biome.CODEC.fieldOf("biome").forGetter(source -> source.biome)
	).apply(instance, LunaBiomeSource::new));

	private final Holder<Biome> biome;

	public LunaBiomeSource(Holder<Biome> biome) {
		this.biome = biome;
	}

	@Override
	protected MapCodec<? extends BiomeSource> codec() {
		return CODEC;
	}

	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return Stream.of(this.biome);
	}

	@Override
	public NoiseBiomeResolver createResolver(Climate.Sampler sampler) {
		return this;
	}

	@Override
	public Holder<Biome> getNoiseBiome(int x, int y, int z) {
		return this.biome;
	}
}
