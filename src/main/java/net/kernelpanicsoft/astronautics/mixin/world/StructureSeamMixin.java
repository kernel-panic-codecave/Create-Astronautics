package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * On a planet, a structure stays whole inside its square (PlanetSurfaces.fits): one that would cross a wrapping edge
 * (its seamless portals would split it: a temple's redstone, a village's paths) isn't placed.
 */
@Mixin(ChunkGenerator.class)
public class StructureSeamMixin {
	@ModifyExpressionValue(method = "tryGenerateStructure", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/structure/Structure;generate(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;JLnet/minecraft/world/level/ChunkPos;ILnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)Lnet/minecraft/world/level/levelgen/structure/StructureStart;"))
	private StructureStart create_astronautics$wholeInside(StructureStart start, @Local(argsOnly = true) RandomState random) {
		return PlanetSurfaces.fits(start, random);
	}
}
