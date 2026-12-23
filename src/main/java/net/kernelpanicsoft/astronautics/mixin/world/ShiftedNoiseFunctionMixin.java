package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A density function's shifted noise (the climate's) on a planet: sampled at its scale there, seamless across its edges (PlanetNoise.scale, sampled). */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$ShiftedNoise")
public abstract class ShiftedNoiseFunctionMixin {
	@Shadow
	@Final
	private DensityFunction.NoiseHolder noise;

	@Shadow
	@Final
	private double xzScale;

	@ModifyExpressionValue(method = "compute", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/DensityFunctions$ShiftedNoise;xzScale:D"))
	private double astronautics$scaled(double scale) {
		return scale * PlanetNoise.scale(noise);
	}

	@ModifyReturnValue(method = "compute", at = @At("RETURN"))
	private double astronautics$sampled(double value, DensityFunction.FunctionContext context) {
		return PlanetNoise.sampled((DensityFunction) (Object) this, noise, value, context, xzScale);
	}
}
