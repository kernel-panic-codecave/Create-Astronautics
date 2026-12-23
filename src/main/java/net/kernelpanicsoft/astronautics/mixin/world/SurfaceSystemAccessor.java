package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A level's surface: the random its depth varies by, block by block, replaceable (PlanetSurfaces: a planet's wraps round). */
@Mixin(SurfaceSystem.class)
public interface SurfaceSystemAccessor {
	@Accessor("noiseRandom")
	PositionalRandomFactory astronautics$noiseRandom();

	@Mutable
	@Accessor("noiseRandom")
	void astronautics$setNoiseRandom(PositionalRandomFactory random);
}
