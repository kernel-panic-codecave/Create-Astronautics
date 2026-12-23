package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSpawn;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A new world's spawn on a planet is on land, however far that is from the map's middle (PlanetSpawn). */
@Mixin(MinecraftServer.class)
public class SpawnOnLandMixin {
	@ModifyExpressionValue(method = "setInitialSpawn", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/biome/Climate$Sampler;findSpawnPosition()Lnet/minecraft/core/BlockPos;"))
	private static BlockPos astronautics$onLand(BlockPos found, @Local(argsOnly = true) ServerLevel level) {
		return PlanetSpawn.onLand(level, found);
	}
}
