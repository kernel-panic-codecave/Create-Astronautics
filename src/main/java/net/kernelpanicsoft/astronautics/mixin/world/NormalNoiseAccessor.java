package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What a noise is the sum of, for sampling it going round a planet (WholeNoise). */
@Mixin(NormalNoise.class)
public interface NormalNoiseAccessor {
	@Accessor("first")
	PerlinNoise astronautics$first();

	@Accessor("second")
	PerlinNoise astronautics$second();

	@Accessor("valueFactor")
	double astronautics$valueFactor();
}
