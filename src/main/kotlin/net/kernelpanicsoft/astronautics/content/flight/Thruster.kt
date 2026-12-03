package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionHand
import kotlin.math.abs
import net.minecraft.world.item.ItemStack
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.Level
import com.mojang.serialization.MapCodec
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import org.joml.Vector3d

/**
 * A thruster of [kind]: its nozzle faces [FACING] (placed facing whoever places it: an engine on a ship's back points
 * back at you) and it pushes its ship the other way, at up to its kind's thrust.
 */
class ThrusterBlock(properties: BlockBehaviour.Properties, val kind: ThrusterKind) : DirectionalBlock(properties), EntityBlock, MultiblockMain {
	init {
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
	}

	override fun codec(): MapCodec<out DirectionalBlock> = simpleCodec { ThrusterBlock(it, kind) }

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(FACING)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
		defaultBlockState().setValue(FACING, context.nearestLookingDirection.opposite).takeIf { fits(context.level, context.clickedPos, it) }

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = ThrusterBlockEntity(pos, state)

	// (Kinds with a Flare effect are drawn whole by it: ThrusterRenderer.)
	override fun getRenderShape(state: BlockState): RenderShape = if (kind.model != null) RenderShape.ENTITYBLOCK_ANIMATED else RenderShape.MODEL

	override fun footprint(state: BlockState): Footprint = kind.footprint

	override fun facing(state: BlockState): Direction = state.getValue(FACING)

	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		if (!level.isClientSide) build(level, pos, state)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) {
			Copycat.dropStyle(level, pos)
			unbuild(level, pos, state)
		}
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		Copycat.use(stack, level, pos, player, hand) ?: super.useItemOn(stack, state, level, pos, player, hand, hit)
}

/** A thruster's state: how hard it's firing now ([throttle], 0..1), sent to clients (its flame) as it changes. */
class ThrusterBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.THRUSTER_ENTITY.get(), pos, state) {
	var throttle = 0.0
		private set
	private var sent = 0.0

	/** The thrust direction in its ship's frame: away from its nozzle. */
	val thrustDirection: Direction get() = blockState.getValue(DirectionalBlock.FACING).opposite

	val kind: ThrusterKind get() = (blockState.block as? ThrusterBlock)?.kind ?: ThrusterKind.HYDROGEN

	override fun addTo(parts: ShipParts) {
		val d = thrustDirection
		val pos = worldPosition
		// (It pushes at its footprint's centre.)
		val at = kind.footprint.centre(blockState.getValue(DirectionalBlock.FACING)).add(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
		parts.thrusters += ShipThruster(this, at, Vector3d(d.stepX.toDouble(), d.stepY.toDouble(), d.stepZ.toDouble()),
			d.axis.ordinal, if (d.axisDirection == Direction.AxisDirection.POSITIVE) 1 else -1, kind.thrust, kind.rcs, kind.propulsion)
	}

	/** Set by the flight physics each step; clients told when it's moved a tenth. */
	fun fire(value: Double) {
		throttle = value
		if (abs(value - sent) > 0.1 || (value == 0.0 && sent != 0.0)) {
			sent = value
			level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
		}
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.putDouble("throttle", sent)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("throttle")) throttle = tag.getDouble("throttle")
	}
}
