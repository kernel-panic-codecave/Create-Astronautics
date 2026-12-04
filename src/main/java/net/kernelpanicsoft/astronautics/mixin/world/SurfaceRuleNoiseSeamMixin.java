package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A surface rule's noise threshold (a pack's too), on a planet, seamless across its wrapping edges (PlanetSurfaces.surfaceNoise). */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$NoiseThresholdConditionSource$1NoiseThresholdCondition")
public class SurfaceRuleNoiseSeamMixin {
	@WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/synth/NormalNoise;getValue(DDD)D"))
	private double create_astronautics$threshold(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 1.0, (nx, nz) -> original.call(noise, nx, y, nz));
	}
}
