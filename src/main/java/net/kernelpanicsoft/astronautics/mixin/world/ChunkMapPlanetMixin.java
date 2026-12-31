package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.kernelpanicsoft.astronautics.world.Vulkan;
import net.minecraft.core.HolderGetter;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A planet's level gets its noise made for a planet (PlanetSurfaces, PlanetNoise): seamless across its wrapping edges,
 * its climate scaled to its size; as the level's chunk map makes its noise state, whatever generator it has.
 *
 * <p>The Nether (Vulkan), and other stars' worlds made as it is, take their upper surface from the overworld's terrain
 * ([Vulkan.surfaced]). Those settings go back through [RandomState.create], which runs its normal noise-wiring over them.
 */
@Mixin(ChunkMap.class)
public class ChunkMapPlanetMixin {
	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/RandomState;create(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;Lnet/minecraft/core/HolderGetter;J)Lnet/minecraft/world/level/levelgen/RandomState;"))
	private RandomState astronautics$planet(NoiseGeneratorSettings settings,
												   HolderGetter<NormalNoise.NoiseParameters> noiseParametersGetter, long levelSeed, Operation<RandomState> original,
												   @Local(argsOnly = true) ServerLevel level) {
		RandomState state = original.call(Vulkan.surfaced(settings, level.registryAccess()), noiseParametersGetter, PlanetSurfaces.seed(level.dimension(), levelSeed));
		return PlanetSurfaces.shape(state, level.dimension());
	}
}
