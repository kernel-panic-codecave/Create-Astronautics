package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.Strata;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Caves and ravines cut through a land's layers as through stone: there only, as what they cut is a tag, every world's. */
@Mixin(WorldCarver.class)
public class StrataCarverMixin {
	@WrapOperation(method = "carveBlock", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/carver/WorldCarver;canReplaceBlock(Lnet/minecraft/world/level/levelgen/carver/CarverConfiguration;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean astronautics$strata(WorldCarver<?> carver, CarverConfiguration config, BlockState state, Operation<Boolean> original,
			@Local(argsOnly = true) CarvingContext context) {
		return original.call(carver, config, state) || Strata.carved(context.randomState(), state);
	}
}
