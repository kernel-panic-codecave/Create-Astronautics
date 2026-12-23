package net.kernelpanicsoft.astronautics.world;

import net.minecraft.world.level.levelgen.DensityFunction;

/** A pack's own density function that's a sample of one noise, as vanilla's Noise and ShiftedNoise are (PlanetNoise). */
public interface PlanetNoiseLeaf {
	DensityFunction.NoiseHolder astronautics$noise();
}
