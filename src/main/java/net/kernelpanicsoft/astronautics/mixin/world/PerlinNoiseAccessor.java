package net.kernelpanicsoft.astronautics.mixin.world;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A noise's octaves, for sampling each going round a planet (WholeNoise). */
@Mixin(PerlinNoise.class)
public interface PerlinNoiseAccessor {
	@Accessor("noiseLevels")
	ImprovedNoise[] astronautics$octaves();

	@Accessor("amplitudes")
	DoubleList astronautics$amplitudes();

	@Accessor("lowestFreqInputFactor")
	double astronautics$inputFactor();

	@Accessor("lowestFreqValueFactor")
	double astronautics$valueFactor();
}
