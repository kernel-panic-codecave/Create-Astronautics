package net.kernelpanicsoft.astronautics.mixin.world;

import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** An octave's own shuffle of its lattice, for sampling it going round a planet (WholeNoise). */
@Mixin(ImprovedNoise.class)
public interface ImprovedNoiseAccessor {
	@Invoker("p")
	int astronautics$shuffled(int index);
}
