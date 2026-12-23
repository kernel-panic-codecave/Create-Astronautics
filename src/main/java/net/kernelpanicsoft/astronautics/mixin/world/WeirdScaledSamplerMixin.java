package net.kernelpanicsoft.astronautics.mixin.world;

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

	@ModifyReturnValue(method = "transform", at = @At("RETURN"))
	private double astronautics$sampled(double value, DensityFunction.FunctionContext context, double input) {
		return PlanetNoise.sampled((DensityFunction) (Object) this, noise, value, context, 1.0);
	}
}
