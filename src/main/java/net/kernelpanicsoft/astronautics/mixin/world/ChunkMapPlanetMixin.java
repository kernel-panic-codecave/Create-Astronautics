package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A planet's level gets its noise made for a planet (PlanetSurfaces, PlanetNoise): seamless across its wrapping edges,
 * its climate scaled to its size; as the level's chunk map makes its noise state, whatever generator it has.
 */
@Mixin(ChunkMap.class)
public class ChunkMapPlanetMixin {
	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/RandomState;create(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;Lnet/minecraft/core/HolderGetter;J)Lnet/minecraft/world/level/levelgen/RandomState;"))
	private RandomState create_astronautics$planet(RandomState state, @Local(argsOnly = true) ServerLevel level) {
		return PlanetSurfaces.shape(state, level.dimension());
	}
}
