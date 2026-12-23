package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetTagged;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * A planet's chunk as it's made: what it interpolates (the terrain) blended as a whole across the planet's edges, at the
 * cell corners it samples it at; its climate sampler the planet's, by latitude, as its level's own is.
 */
@Mixin(NoiseChunk.class)
public class NoiseChunkPlanetMixin {
	@Unique
	@Nullable
	private PlanetNoise.Shape astronautics$shape;

	/** (Known before its functions are wired.) */
	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/RandomState;router()Lnet/minecraft/world/level/levelgen/NoiseRouter;"))
	private NoiseRouter astronautics$planet(NoiseRouter router, @Local(argsOnly = true) RandomState state) {
		astronautics$shape = PlanetSurfaces.shapeOf(state);
		return router;
	}

	@ModifyArg(method = "wrapNew", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/NoiseChunk$NoiseInterpolator;<init>(Lnet/minecraft/world/level/levelgen/NoiseChunk;Lnet/minecraft/world/level/levelgen/DensityFunction;)V"))
	private DensityFunction astronautics$seamless(DensityFunction interpolated) {
		return astronautics$shape == null ? interpolated : PlanetNoise.seamless(interpolated, astronautics$shape);
	}

	@ModifyReturnValue(method = "cachedClimateSampler", at = @At("RETURN"))
	private Climate.Sampler astronautics$latitudes(Climate.Sampler sampler) {
		if (astronautics$shape != null) ((PlanetTagged) (Object) sampler).astronautics$setPlanet(astronautics$shape);
		return sampler;
	}
}
