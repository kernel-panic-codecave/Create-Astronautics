package net.kernelpanicsoft.astronautics.mixin.compat.tectonic;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.kernelpanicsoft.astronautics.world.PlanetNoiseLeaf;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Tectonic's noises, sampled by a function of its own where its config has them scale smoothly (else it makes vanilla's
 * of them, as it's mapped): on a planet sampled at its scale there and seamless across its edges, as vanilla's are
 * (NoiseFunctionMixin), and shown to what maps it, as vanilla's are.
 */
@Pseudo
@Mixin(targets = "dev.worldgen.tectonic.worldgen.densityfunction.ConfigNoise", remap = false)
public abstract class ConfigNoiseMixin implements PlanetNoiseLeaf {
	@Shadow
	@Final
	private DensityFunction.NoiseHolder noise;

	@Shadow
	@Final
	private double scale;

	@Override
	public DensityFunction.NoiseHolder astronautics$noise() {
		return noise;
	}

	@ModifyExpressionValue(method = "compute", at = @At(value = "FIELD", target = "Ldev/worldgen/tectonic/worldgen/densityfunction/ConfigNoise;scale:D"))
	private double astronautics$scaled(double scale) {
		return scale * PlanetNoise.scale(noise);
	}

	/** (A planet's that goes round of itself, WholeNoise.) */
	@WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction$NoiseHolder;getValue(DDD)D"))
	private double astronautics$whole(DensityFunction.NoiseHolder holder, double x, double y, double z, Operation<Double> original) {
		return PlanetNoise.whole(holder) ? PlanetNoise.value(holder, x, y, z, scale * PlanetNoise.scale(noise), y == 0.0) : original.call(holder, x, y, z);
	}

	@ModifyReturnValue(method = "compute", at = @At("RETURN"))
	private double astronautics$sampled(double value, DensityFunction.FunctionContext context) {
		return PlanetNoise.sampled((DensityFunction) (Object) this, noise, value, context, scale);
	}

	@ModifyReturnValue(method = "mapAll", at = @At("RETURN"))
	private DensityFunction astronautics$shown(DensityFunction mapped, DensityFunction.Visitor visitor) {
		return mapped instanceof PlanetNoiseLeaf ? visitor.apply(mapped) : mapped;
	}
}
