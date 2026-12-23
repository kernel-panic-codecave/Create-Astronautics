package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetTagged;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The terrain's base noise, a planet's seamless across its edges (PlanetNoise.blended). */
@Mixin(BlendedNoise.class)
public abstract class BlendedNoiseMixin implements PlanetTagged, Cloneable {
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

	@ModifyReturnValue(method = "compute", at = @At("RETURN"))
	private double astronautics$seamless(double value, DensityFunction.FunctionContext context) {
		return astronautics$planet == null ? value : PlanetNoise.blended((DensityFunction) (Object) this, astronautics$planet, value, context);
	}
}
