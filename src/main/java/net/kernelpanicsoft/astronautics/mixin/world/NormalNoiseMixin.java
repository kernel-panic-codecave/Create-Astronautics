package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetTagged;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;


/** A noise, tagged with how its planet has it sampled (PlanetNoise.Sampled); what samples it asks (NoiseFunctionMixin). */
@Mixin(NormalNoise.class)
public abstract class NormalNoiseMixin implements PlanetTagged, Cloneable {
	@Unique
	@Nullable
	private Object astronautics$planet;

	@Override
	@Nullable
	public Object astronautics$planet() {
		return astronautics$planet;
	}

	@Override
	public void astronautics$setPlanet(@Nullable Object planet) {
		astronautics$planet = planet;
	}

	@Override
	public Object astronautics$another() {
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new AssertionError(e);
		}
	}
}
