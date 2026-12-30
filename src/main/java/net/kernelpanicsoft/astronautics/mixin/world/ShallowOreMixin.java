package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kernelpanicsoft.astronautics.world.Ores;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A planet's own biomes have the ores of the ground under them (Ores). */
@Mixin(BiomeFilter.class)
public class ShallowOreMixin {
	@ModifyReturnValue(method = "shouldPlace", at = @At("RETURN"))
	private boolean astronautics$shallow(boolean has, PlacementContext context, RandomSource random, BlockPos pos) {
		return has || Ores.shallow(context, pos);
	}
}
