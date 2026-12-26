package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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

	@Shadow
	@Final
	private double yScale;

	@ModifyExpressionValue(method = "compute", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/DensityFunctions$ShiftedNoise;xzScale:D"))
	private double astronautics$scaled(double scale) {
		return scale * PlanetNoise.scale(noise);
	}

	/** (What moves it across, its shifts along x and z, at its scale too: PlanetNoise.moved.) */
	@ModifyExpressionValue(method = "compute", at = {
		@At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/world/level/levelgen/DensityFunction;compute(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;)D"),
		@At(value = "INVOKE", ordinal = 2, target = "Lnet/minecraft/world/level/levelgen/DensityFunction;compute(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;)D")})
	private double astronautics$moved(double shift) {
		return PlanetNoise.moved(noise, shift);
	}

	/** (A planet's that goes round of itself, WholeNoise.) */
	@WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction$NoiseHolder;getValue(DDD)D"))
	private double astronautics$whole(DensityFunction.NoiseHolder holder, double x, double y, double z, Operation<Double> original) {
		return PlanetNoise.whole(holder) ? PlanetNoise.value(holder, x, y, z, xzScale * PlanetNoise.scale(noise), yScale == 0.0) : original.call(holder, x, y, z);
	}

	@ModifyReturnValue(method = "compute", at = @At("RETURN"))
	private double astronautics$sampled(double value, DensityFunction.FunctionContext context) {
		return PlanetNoise.sampled((DensityFunction) (Object) this, noise, value, context, xzScale);
	}
}
