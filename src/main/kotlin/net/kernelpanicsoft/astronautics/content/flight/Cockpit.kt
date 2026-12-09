package net.kernelpanicsoft.astronautics.content.flight

import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionHand
import org.joml.Vector3f
import net.minecraft.world.item.ItemStack
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.Level
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties

/**
 * A cockpit's block entity: its ship can be flown. Its pilot's controls ([move], [turn], in the cockpit's frame: as
 * [PilotInput]'s; [dampeners], [sas]) are kept and sent to clients as they change, for its stick and holograms (CockpitEffect)
 * as everyone sees them.
 */
class CockpitBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.COCKPIT_ENTITY.get(), pos, state) {
	val move = Vector3f()
	val turn = Vector3f()
	var dampeners = false
		private set
	var sas = true
		private set

	override fun addTo(parts: ShipParts) {
		parts.cockpits++
	}

	/** Its pilot's [input] now (server); clients told when it's moved a twentieth or the dampeners or SAS flipped. */
	fun show(input: PilotInput) {
		val newMove = Vector3f(input.move.x.toFloat(), input.move.y.toFloat(), input.move.z.toFloat())
		val newTurn = Vector3f(input.turn.x.toFloat(), input.turn.y.toFloat(), input.turn.z.toFloat())
		if (newMove.distance(move) < 0.05f && newTurn.distance(turn) < 0.05f && input.dampeners == dampeners && input.sas == sas) return
		move.set(newMove); turn.set(newTurn); dampeners = input.dampeners; sas = input.sas
		level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.putFloat("mx", move.x); tag.putFloat("my", move.y); tag.putFloat("mz", move.z)
		tag.putFloat("tx", turn.x); tag.putFloat("ty", turn.y); tag.putFloat("tz", turn.z)
		tag.putBoolean("dampeners", dampeners)
		tag.putBoolean("sas", sas)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (!tag.contains("mx")) return
		move.set(tag.getFloat("mx"), tag.getFloat("my"), tag.getFloat("mz"))
		turn.set(tag.getFloat("tx"), tag.getFloat("ty"), tag.getFloat("tz"))
		dampeners = tag.getBoolean("dampeners")
		sas = !tag.contains("sas") || tag.getBoolean("sas")
	}
}

/**
 * A cockpit: a seat (Create's: sit in it) facing its ship's forward. Sitting in it flies the ship: movement keys move
 * it along its axes, the mouse turns it, Q and E roll (FlightClient). Drawn whole by its Flare effect from its
 * [model] (CockpitEffect: stick, throttle, holograms); it fills its [footprint] (a control seat's console ahead, a
 * cockpit's hull round it; the space over the seat passable: the pilot's head is in it).
 */
class CockpitBlock(properties: BlockBehaviour.Properties, val model: String, private val footprint: Footprint) :
	SeatBlock(properties, DyeColor.GRAY), EntityBlock, MultiblockMain {
	init {
		registerDefaultState(defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		super.createBlockStateDefinition(builder)
		builder.add(HorizontalDirectionalBlock.FACING)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
		(super.getStateForPlacement(context) ?: defaultBlockState()).setValue(HorizontalDirectionalBlock.FACING, context.horizontalDirection)
			.takeIf { fits(context.level, context.clickedPos, it) }

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CockpitBlockEntity(pos, state)

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun footprint(state: BlockState): Footprint = footprint

	override fun facing(state: BlockState): Direction = forward(state)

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

	companion object {
		/** A cockpit's forward. */
		fun forward(state: BlockState): Direction = state.getValue(BlockStateProperties.HORIZONTAL_FACING)
	}
}
