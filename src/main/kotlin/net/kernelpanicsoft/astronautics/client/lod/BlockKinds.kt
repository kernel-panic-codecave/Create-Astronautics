package net.kernelpanicsoft.astronautics.client.lod

import net.minecraft.client.renderer.ItemBlockRenderTypes
import net.minecraft.client.renderer.RenderType
import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.PowderSnowBlock
import net.minecraft.world.level.block.state.BlockState

/** What a ship's blocks are to the mesher, and their plain colours. (VoxelLod has its own of both for the ground, leaves and plants by themselves.) */
object BlockKinds {
	fun of(state: BlockState): LodMesher.Kind = when {
		state.isAir -> LodMesher.Kind.AIR
		state.block is LiquidBlock ->
			if (ItemBlockRenderTypes.getRenderLayer(state.fluidState) == RenderType.translucent()) LodMesher.Kind.CLEAR_FLUID else LodMesher.Kind.FLUID
		state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) || state.block is PowderSnowBlock -> LodMesher.Kind.OPAQUE
		ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.translucent() -> LodMesher.Kind.CLEAR
		!state.fluidState.isEmpty -> LodMesher.Kind.WATERLOGGED
		else -> LodMesher.Kind.SEE_THROUGH
	}

	/** [state]'s colour on a map, for before it's drawn. */
	fun colour(state: BlockState): Int {
		if (state.fluidState.`is`(FluidTags.WATER)) return 0x3463BE
		val c = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col
		return if (c == 0) 0x7F7F7F else c
	}
}
