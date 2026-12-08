package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.kernelpanicsoft.astronautics.world.Vulkan;
import net.kernelpanicsoft.astronautics.world.VulkanAquifer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.carver.NetherWorldCarver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The Nether's cave carver ignores fluid levels (lava low down, cave air everywhere else), which on Vulkan's surface
 * cut air out from under the lava sea. Above the crust it asks the chunk's aquifer instead ([VulkanAquifer]), as the
 * overworld's carvers do: lava where the sea or a pocket reaches, air in dry caves, and nothing carved at a barrier.
 */
@Mixin(NetherWorldCarver.class)
public class NetherCarverMixin {
	@WrapOperation(method = "carveBlock", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState create_astronautics$askTheAquifer(ChunkAccess chunk, BlockPos pos, BlockState state, boolean moved,
			Operation<BlockState> original, @Local(argsOnly = true) Aquifer aquifer) {
		if (!(aquifer instanceof VulkanAquifer) || pos.getY() < Vulkan.CRUST_TOP) return original.call(chunk, pos, state, moved);
		BlockState carved = aquifer.computeSubstance(new DensityFunction.SinglePointContext(pos.getX(), pos.getY(), pos.getZ()), 0.0);
		if (carved == null) return chunk.getBlockState(pos);
		if (carved.isAir()) carved = state;
		BlockState previous = original.call(chunk, pos, carved, moved);
		if (aquifer.shouldScheduleFluidUpdate() && !carved.getFluidState().isEmpty()) chunk.markPosForPostprocessing(pos);
		return previous;
	}
}
