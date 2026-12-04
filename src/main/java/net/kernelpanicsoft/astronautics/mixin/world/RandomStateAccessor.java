package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A level's noise state, its router and climate sampler replaceable (PlanetNoise: a planet's, after they're made). */
@Mixin(RandomState.class)
public interface RandomStateAccessor {
	@Mutable
	@Accessor("router")
	void create_astronautics$setRouter(NoiseRouter router);

	@Mutable
	@Accessor("sampler")
	void create_astronautics$setSampler(Climate.Sampler sampler);
}
