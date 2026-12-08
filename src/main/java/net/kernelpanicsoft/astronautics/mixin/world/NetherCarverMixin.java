package net.kernelpanicsoft.astronautics.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.NetherWorldCarver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The Nether's cave carver ignores fluid levels (lava low down, cave air everywhere else). On Vulkan's surface that
 * cuts air out from under the lava sea and leaves its lava hanging; so there, between the crust and the sea's level,
 * what it carves fills with lava as an aquifer would. (Vulkan's generator: 256 tall from 0; NetherChunkGeneratorMixin.)
 */
@Mixin(NetherWorldCarver.class)
public class NetherCarverMixin {
	private static final int CRUST_TOP = 128;
	private static final int SEA_LEVEL = 144;

	@WrapOperation(method = "carveBlock", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState create_astronautics$floodBelowLavaSea(ChunkAccess chunk, BlockPos pos, BlockState state, boolean moved,
			Operation<BlockState> original, @Local(argsOnly = true) CarvingContext context) {
		boolean vulkan = context.getMinGenY() == 0 && context.getGenDepth() == 256;
		if (vulkan && pos.getY() >= CRUST_TOP && pos.getY() < SEA_LEVEL && state.isAir())
			state = Blocks.LAVA.defaultBlockState();
		return original.call(chunk, pos, state, moved);
	}
}
