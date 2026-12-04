package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A planet's surface materials (depth of dirt and sand, badlands' and icebergs' pillars, clay bands) seamless across its
 * wrapping edges: each noise sampled through PlanetSurfaces.surfaceNoise, at its call's scale (blocks to noise).
 */
@Mixin(SurfaceSystem.class)
public class SurfaceSystemSeamMixin {
	private static final String GET_VALUE = "Lnet/minecraft/world/level/levelgen/synth/NormalNoise;getValue(DDD)D";

	@WrapOperation(method = {"getSurfaceDepth", "getSurfaceSecondary", "getBand"}, at = @At(value = "INVOKE", target = GET_VALUE))
	private double create_astronautics$unscaled(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 1.0, (nx, nz) -> original.call(noise, nx, y, nz));
	}

	@WrapOperation(method = "erodedBadlandsExtension", at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 0))
	private double create_astronautics$badlandsSurface(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 1.0, (nx, nz) -> original.call(noise, nx, y, nz));
	}

	@WrapOperation(method = "erodedBadlandsExtension", at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 1))
	private double create_astronautics$badlandsPillar(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 0.2, (nx, nz) -> original.call(noise, nx, y, nz));
	}

	@WrapOperation(method = "erodedBadlandsExtension", at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 2))
	private double create_astronautics$badlandsRoof(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 0.75, (nx, nz) -> original.call(noise, nx, y, nz));
	}

	@WrapOperation(method = "frozenOceanExtension", at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 0))
	private double create_astronautics$icebergSurface(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 1.0, (nx, nz) -> original.call(noise, nx, y, nz));
	}

	@WrapOperation(method = "frozenOceanExtension", at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 1))
	private double create_astronautics$icebergPillar(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 1.28, (nx, nz) -> original.call(noise, nx, y, nz));
	}

	@WrapOperation(method = "frozenOceanExtension", at = @At(value = "INVOKE", target = GET_VALUE, ordinal = 2))
	private double create_astronautics$icebergRoof(NormalNoise noise, double x, double y, double z, Operation<Double> original) {
		return PlanetSurfaces.surfaceNoise(noise, x, y, z, 1.17, (nx, nz) -> original.call(noise, nx, y, nz));
	}
}
