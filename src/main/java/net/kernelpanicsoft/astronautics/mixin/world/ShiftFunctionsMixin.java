package net.kernelpanicsoft.astronautics.mixin.world;

import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The noises that jitter others' coordinates, on a planet seamless across its edges (PlanetNoise.sampled). */
@Mixin(targets = {"net.minecraft.world.level.levelgen.DensityFunctions$Shift", "net.minecraft.world.level.levelgen.DensityFunctions$ShiftA", "net.minecraft.world.level.levelgen.DensityFunctions$ShiftB"})
public abstract class ShiftFunctionsMixin {
	@Shadow(remap = false)
	@Final
	private DensityFunction.NoiseHolder offsetNoise;

	/** (A planet's that goes round of itself, WholeNoise.) */
	@Inject(method = "compute(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;)D", at = @At("HEAD"), cancellable = true)
	private void astronautics$whole(DensityFunction.FunctionContext context, CallbackInfoReturnable<Double> cir) {
		if (PlanetNoise.whole(offsetNoise)) cir.setReturnValue(PlanetNoise.shift((DensityFunction) (Object) this, offsetNoise, context));
	}

	@ModifyReturnValue(method = "compute(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;)D", at = @At("RETURN"))
	private double astronautics$sampled(double value, DensityFunction.FunctionContext context) {
		return PlanetNoise.sampled((DensityFunction) (Object) this, offsetNoise, value, context, 1.0);
	}
}
