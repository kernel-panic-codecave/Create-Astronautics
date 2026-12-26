package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The spaghetti caves' noise, on a planet seamless across its edges, what scales it with it (PlanetNoise.sampled). */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$WeirdScaledSampler")
public abstract class WeirdScaledSamplerMixin {
	@Shadow
	@Final
	private DensityFunction.NoiseHolder noise;

	/** (A planet's that goes round of itself, WholeNoise.) */
	@WrapOperation(method = "transform", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction$NoiseHolder;getValue(DDD)D"))
	private double astronautics$whole(DensityFunction.NoiseHolder holder, double x, double y, double z, Operation<Double> original, @Local(ordinal = 1) double rarity) {
		return PlanetNoise.whole(holder) ? PlanetNoise.value(holder, x, y, z, 1.0 / rarity, false) : original.call(holder, x, y, z);
	}

	@ModifyReturnValue(method = "transform", at = @At("RETURN"))
	private double astronautics$sampled(double value, DensityFunction.FunctionContext context, double input) {
		return PlanetNoise.sampled((DensityFunction) (Object) this, noise, value, context, 1.0);
	}
}
