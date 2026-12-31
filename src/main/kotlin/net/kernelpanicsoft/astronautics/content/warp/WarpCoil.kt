package net.kernelpanicsoft.astronautics.content.warp

import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition

/** A warp drive's coil ([WarpDrive]): a block by itself; part of a drive ([WarpDrive.FORMED]), drawn by its core, and light goes through. */
class WarpCoilBlock(properties: Properties) : Block(properties) {
	init {
		registerDefaultState(stateDefinition.any().setValue(WarpDrive.FORMED, false))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(WarpDrive.FORMED)
	}

	override fun getRenderShape(state: BlockState): RenderShape = if (state.getValue(WarpDrive.FORMED)) RenderShape.INVISIBLE else RenderShape.MODEL

	override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean = state.getValue(WarpDrive.FORMED)

	override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos): Int = if (state.getValue(WarpDrive.FORMED)) 0 else super.getLightBlock(state, level, pos)

	override fun getShadeBrightness(state: BlockState, level: BlockGetter, pos: BlockPos): Float = if (state.getValue(WarpDrive.FORMED)) 1f else super.getShadeBrightness(state, level, pos)
}
