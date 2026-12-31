package net.kernelpanicsoft.astronautics.content.flight

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** A seat with a back to it, to sit at a control panel in: one of Create's, only a seat (the panel's what flies). Its back's behind whoever placed it. */
class HelmSeatBlock(properties: BlockBehaviour.Properties) : SeatBlock(properties, DyeColor.RED) {
	init {
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		super.createBlockStateDefinition(builder)
		builder.add(FACING)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
		(super.getStateForPlacement(context) ?: defaultBlockState()).setValue(FACING, context.horizontalDirection)

	override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

	override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPES.getValue(state.getValue(FACING))

	// (Create's dyes its own seats: it'd turn this into one of them.)
	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		super.useItemOn(if (DyeColor.getColor(stack) != null) ItemStack.EMPTY else stack, state, level, pos, player, hand, hit)

	companion object {
		private val FACING = BlockStateProperties.HORIZONTAL_FACING

		private val SHAPES: Map<Direction, VoxelShape> = Direction.Plane.HORIZONTAL.associateWith { facing ->
			val x = -facing.stepX * 0.4; val z = -facing.stepZ * 0.4
			val half = { along: Int -> if (along != 0) 0.1 else 0.4 }
			Shapes.or(box(2.0, 0.0, 2.0, 14.0, 8.0, 14.0), Shapes.box(0.5 + x - half(facing.stepX), 0.5, 0.5 + z - half(facing.stepZ), 0.5 + x + half(facing.stepX), 1.5, 0.5 + z + half(facing.stepZ)))
		}
	}
}
