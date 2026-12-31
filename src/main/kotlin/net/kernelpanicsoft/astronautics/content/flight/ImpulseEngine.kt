package net.kernelpanicsoft.astronautics.content.flight

import com.mojang.serialization.MapCodec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import org.joml.Vector3f
import kotlin.math.PI

/**
 * An impulse engine: a section of a deck, one block, pushing away from its back ([FACING]) as any thruster. Sections side by side
 * join into one long deck ([LEFT], [RIGHT]: whether it goes on at each of its ends), laid either way across its back ([TURNED]). One put
 * beside another is laid as that is; one alone is turned to join what's put beside it.
 */
class ImpulseEngineBlock(properties: BlockBehaviour.Properties) : ThrusterBlock(properties, ThrusterKind.IMPULSE) {
	init {
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(TURNED, false).setValue(LEFT, false).setValue(RIGHT, false))
	}

	override fun codec(): MapCodec<out DirectionalBlock> = CODEC

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		super.createBlockStateDefinition(builder)
		builder.add(TURNED, LEFT, RIGHT)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
		val level = context.level
		val pos = context.clickedPos
		// (The deck it's put on the end of, if it is: the one clicked first.)
		val clicked = context.clickedFace.opposite
		val beside = if (context.isSecondaryUseActive) null else (listOf(clicked) + Direction.entries).firstOrNull { d ->
			val other = level.getBlockState(pos.relative(d))
			other.block === this && d.axis != other.getValue(FACING).axis && (alone(other) || right(other).axis == d.axis)
		}
		val facing = beside?.let { level.getBlockState(pos.relative(it)).getValue(FACING) } ?: context.nearestLookingDirection.opposite
		// (Alone, it lies level; on a floor or a ceiling, across the way it's looked at.)
		val along = (beside ?: if (facing.axis == Direction.Axis.Y) context.horizontalDirection.clockWise else facing.clockWise).axis
		return joined(laid(defaultBlockState().setValue(FACING, facing), along), level, pos)
	}

	override fun updateShape(state: BlockState, direction: Direction, neighbour: BlockState, level: LevelAccessor, pos: BlockPos, at: BlockPos): BlockState {
		if (direction.axis == state.getValue(FACING).axis) return state
		val turned = if (alone(state) && neighbour.block === this && neighbour.getValue(FACING) == state.getValue(FACING) && right(neighbour).axis == direction.axis) laid(state, direction.axis) else state
		return joined(turned, level, pos)
	}

	/** [state] with its ends as what's beside it at [pos] has them. */
	private fun joined(state: BlockState, level: BlockGetter, pos: BlockPos): BlockState {
		val right = right(state)
		fun goesOn(d: Direction) = level.getBlockState(pos.relative(d)).let { it.block === this && it.getValue(FACING) == state.getValue(FACING) && right(it).axis == right.axis }
		return state.setValue(LEFT, goesOn(right.opposite)).setValue(RIGHT, goesOn(right))
	}

	companion object {
		private val CODEC: MapCodec<ImpulseEngineBlock> = simpleCodec(::ImpulseEngineBlock)

		val FACING = DirectionalBlock.FACING
		val TURNED: BooleanProperty = BooleanProperty.create("turned")
		val LEFT: BooleanProperty = BooleanProperty.create("left")
		val RIGHT: BooleanProperty = BooleanProperty.create("right")

		private fun alone(state: BlockState) = !state.getValue(LEFT) && !state.getValue(RIGHT)

		/** The way the deck runs on to at [state]'s right (its model's +X). */
		fun right(state: BlockState): Direction {
			val way = Vector3f(1f, 0f, 0f)
			if (state.getValue(TURNED)) way.rotateY(PI.toFloat() / 2f)
			state.getValue(FACING).rotation.transform(way)
			return Direction.getNearest(way.x, way.y, way.z)
		}

		/** [state] laid along [axis] (across its back). */
		fun laid(state: BlockState, axis: Direction.Axis): BlockState = if (right(state).axis == axis) state else state.cycle(TURNED)
	}
}
