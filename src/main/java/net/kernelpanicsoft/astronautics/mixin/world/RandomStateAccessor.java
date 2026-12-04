package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.world.level.biome.Climate;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/**
 * A level's noise state: its router, climate sampler and positional randoms replaceable, its noises made so far
 * readable (PlanetSurfaces: a planet's, after they're made).
 */
@Mixin(RandomState.class)
public interface RandomStateAccessor {
	@Mutable
	@Accessor("router")
	void create_astronautics$setRouter(NoiseRouter router);

	@Mutable
	@Accessor("sampler")
	void create_astronautics$setSampler(Climate.Sampler sampler);

	@Mutable
	@Accessor("aquiferRandom")
	void create_astronautics$setAquiferRandom(PositionalRandomFactory random);

	@Mutable
	@Accessor("oreRandom")
	void create_astronautics$setOreRandom(PositionalRandomFactory random);

	@Accessor("noiseIntances")
	Map<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> create_astronautics$noises();
}
