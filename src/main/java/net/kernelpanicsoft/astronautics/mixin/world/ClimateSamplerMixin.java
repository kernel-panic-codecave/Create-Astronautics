package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetTagged;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** A climate sampler, a planet's by latitude (PlanetNoise.temperature, humidity, erosion): its level's own, and each chunk's as it's made. */
@Mixin(Climate.Sampler.class)
public abstract class ClimateSamplerMixin implements PlanetTagged {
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

	@Unique
	private static final String COMPUTE = "Lnet/minecraft/world/level/levelgen/DensityFunction;compute(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;)D";

	@ModifyExpressionValue(method = "sample", at = @At(value = "INVOKE", target = COMPUTE, ordinal = 0))
	private double astronautics$temperature(double value, @Local DensityFunction.SinglePointContext at) {
		return astronautics$planet == null ? value : PlanetNoise.temperature(astronautics$planet, value, at.blockX(), at.blockZ());
	}

	@ModifyExpressionValue(method = "sample", at = @At(value = "INVOKE", target = COMPUTE, ordinal = 1))
	private double astronautics$humidity(double value, @Local DensityFunction.SinglePointContext at) {
		return astronautics$planet == null ? value : PlanetNoise.humidity(astronautics$planet, value, at.blockX(), at.blockZ());
	}

	@ModifyExpressionValue(method = "sample", at = @At(value = "INVOKE", target = COMPUTE, ordinal = 3))
	private double astronautics$erosion(double value, @Local DensityFunction.SinglePointContext at) {
		return astronautics$planet == null ? value : PlanetNoise.erosion(astronautics$planet, value, at.blockX(), at.blockZ());
	}
}
