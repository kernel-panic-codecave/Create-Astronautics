package net.kernelpanicsoft.astronautics.mixin.world;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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

	@Shadow
	@Final
	private double xzMultiplier;

	@Shadow
	@Final
	private double xzFactor;

	/** (Each octave of a planet's that goes round of itself, WholeNoise: which of the two limits it's nearer.) */
	@WrapOperation(method = "compute", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/world/level/levelgen/synth/ImprovedNoise;noise(DDDDD)D"))
	private double astronautics$wholeMain(ImprovedNoise octave, double x, double y, double z, double step, double most, Operation<Double> original,
			@Local(argsOnly = true) DensityFunction.FunctionContext context, @Local(index = 25) double scale) {
		return PlanetNoise.whole(astronautics$planet) ? PlanetNoise.octave(octave, astronautics$planet, context, xzMultiplier / xzFactor * scale, y, step, most)
			: original.call(octave, x, y, z, step, most);
	}

	/** (And the limits' own.) */
	@WrapOperation(method = "compute", at = {@At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/world/level/levelgen/synth/ImprovedNoise;noise(DDDDD)D"), @At(value = "INVOKE", ordinal = 2, target = "Lnet/minecraft/world/level/levelgen/synth/ImprovedNoise;noise(DDDDD)D")})
	private double astronautics$wholeLimits(ImprovedNoise octave, double x, double y, double z, double step, double most, Operation<Double> original,
			@Local(argsOnly = true) DensityFunction.FunctionContext context, @Local(index = 25) double scale) {
		return PlanetNoise.whole(astronautics$planet) ? PlanetNoise.octave(octave, astronautics$planet, context, xzMultiplier * scale, y, step, most)
			: original.call(octave, x, y, z, step, most);
	}

	@ModifyReturnValue(method = "compute", at = @At("RETURN"))
	private double astronautics$seamless(double value, DensityFunction.FunctionContext context) {
		return astronautics$planet == null ? value : PlanetNoise.blended((DensityFunction) (Object) this, astronautics$planet, value, context);
	}
}
