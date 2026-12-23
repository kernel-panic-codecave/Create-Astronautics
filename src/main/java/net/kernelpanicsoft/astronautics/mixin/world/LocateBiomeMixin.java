package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Pair;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.commands.LocateCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

/** /locate biome on a planet whose biomes are wider and further apart looks further, by longer steps: as many places looked at. */
@Mixin(LocateCommand.class)
public abstract class LocateBiomeMixin {
	@WrapOperation(
		method = "locateBiome",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;findClosestBiome3d(Ljava/util/function/Predicate;Lnet/minecraft/core/BlockPos;III)Lcom/mojang/datafixers/util/Pair;")
	)
	private static Pair<BlockPos, Holder<Biome>> astronautics$further(ServerLevel level, Predicate<Holder<Biome>> biome, BlockPos from, int reach, int step, int stepY,
		Operation<Pair<BlockPos, Holder<Biome>>> original) {
		int times = PlanetSurfaces.INSTANCE.wideBiomes(level) ? 5 : 1;
		return original.call(level, biome, from, reach * times, step * times, stepY);
	}
}
