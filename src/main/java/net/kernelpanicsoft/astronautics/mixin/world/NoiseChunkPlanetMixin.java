package net.kernelpanicsoft.astronautics.mixin.world;

import net.kernelpanicsoft.astronautics.world.PlanetTagged;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.Ores;
import net.kernelpanicsoft.astronautics.world.PlanetLand;
import net.kernelpanicsoft.astronautics.world.RiverAquifer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.kernelpanicsoft.astronautics.world.PlanetNoise;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A planet's chunk as it's made: its rivers' water in it; its climate sampler the planet's, by latitude, as its level's own is.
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

	/** The Realistic land's rivers' water and volcanoes' lava, and the rock that holds it. */
	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/Aquifer;create(Lnet/minecraft/world/level/levelgen/NoiseChunk;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/levelgen/NoiseRouter;Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;IILnet/minecraft/world/level/levelgen/Aquifer$FluidPicker;)Lnet/minecraft/world/level/levelgen/Aquifer;"))
	private Aquifer astronautics$rivers(NoiseChunk chunk, ChunkPos pos, NoiseRouter router, PositionalRandomFactory random, int minY, int height, Aquifer.FluidPicker picker,
			Operation<Aquifer> original, @Local(argsOnly = true) RandomState state, @Local(argsOnly = true) NoiseGeneratorSettings settings) {
		Aquifer inner = original.call(chunk, pos, router, random, minY, height, picker);
		PlanetLand land = PlanetSurfaces.land(state);
		return land == null ? inner : new RiverAquifer(inner, land, settings.defaultFluid(), settings.seaLevel());
	}

	/** Its large veins, as rich as it is in what's in them. */
	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/OreVeinifier;create(Lnet/minecraft/world/level/levelgen/DensityFunction;Lnet/minecraft/world/level/levelgen/DensityFunction;Lnet/minecraft/world/level/levelgen/DensityFunction;Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;)Lnet/minecraft/world/level/levelgen/NoiseChunk$BlockStateFiller;"))
	private NoiseChunk.BlockStateFiller astronautics$veins(DensityFunction toggle, DensityFunction ridged, DensityFunction gap, PositionalRandomFactory random,
			Operation<NoiseChunk.BlockStateFiller> original, @Local(argsOnly = true) RandomState state) {
		NoiseChunk.BlockStateFiller own = Ores.veins(state, toggle, ridged, gap, random);
		return own == null ? original.call(toggle, ridged, gap, random) : own;
	}

	@ModifyReturnValue(method = "cachedClimateSampler", at = @At("RETURN"))
	private Climate.Sampler astronautics$latitudes(Climate.Sampler sampler) {
		if (astronautics$shape != null) ((PlanetTagged) (Object) sampler).astronautics$setPlanet(astronautics$shape);
		return sampler;
	}
}
