package net.kernelpanicsoft.relativity.content.flight

import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.item.BlockItem
import net.minecraft.world.entity.player.Player
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionHand
import net.minecraft.sounds.SoundSource
import net.minecraft.nbt.NbtUtils
import net.minecraft.core.registries.Registries
import org.joml.Vector3f
import kotlin.math.abs
import net.minecraft.world.item.ItemStack
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.Level
import com.mojang.serialization.MapCodec
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import net.kernelpanicsoft.relativity.content.RelativityBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import org.joml.Vector3d

/**
 * A part of a ship's flight (thruster, gyroscope, cockpit): known to [Flight] while it's loaded, so the ship it's on
 * finds it each physics step. Its casing may be styled as another block ([material], Copycat: drawn in its texture),
 * kept and sent to clients with each part's own state ([writeSynced]).
 */
open class FlightPartBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : BlockEntity(type, pos, state) {
	/** The block its casing is styled as, or null (its own metal). */
	var material: BlockState? = null
		private set

	/** Styles its casing as [state] (null: its own metal again); clients told. */
	fun style(state: BlockState?) {
		material = state
		setChanged()
		level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
	}

	/** What clients are sent of it: its style; each part adds its own. */
	protected open fun writeSynced(tag: CompoundTag) {
		tag.putBoolean("styled", material != null)
		material?.let { tag.put("material", NbtUtils.writeBlockState(it)) }
	}

	override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = CompoundTag().also(::writeSynced)

	override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

	override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.saveAdditional(tag, registries)
		tag.putBoolean("styled", material != null)
		material?.let { tag.put("material", NbtUtils.writeBlockState(it)) }
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("styled")) {
			material = if (tag.getBoolean("styled")) NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("material")) else null
		}
	}

	override fun onLoad() {
		super.onLoad()
		level?.let { Flight.load(it, worldPosition) }
	}

	override fun setRemoved() {
		super.setRemoved()
		level?.let { Flight.unload(it, worldPosition) }
	}

	/** Adds this part to its ship's [parts] (each kind of part its own way). */
	open fun addTo(parts: ShipParts) {}
}

/**
 * A gyroscope's block entity: it counts toward its ship's torque; how hard it's giving it ([effort], −1..1, the sign
 * which way: its gimbal swings that way, GyroscopeEffect) is set each physics step and sent to clients as it changes.
 */
class GyroscopeBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(RelativityBlocks.GYROSCOPE_ENTITY.get(), pos, state) {
	var effort = 0f
		private set
	private var sent = 0f

	override fun addTo(parts: ShipParts) {
		parts.gyroscopes += this
	}

	/** Set by the flight physics each step; clients told when it's moved a tenth. */
	fun drive(value: Float) {
		effort = value
		if (abs(value - sent) > 0.1f || (value == 0f && sent != 0f)) {
			sent = value
			level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
		}
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.putFloat("effort", sent)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("effort")) effort = tag.getFloat("effort")
	}
}

/**
 * A cockpit's block entity: its ship can be flown. Its pilot's controls ([move], [turn], in the cockpit's frame: as
 * [PilotInput]'s; [dampeners]) are kept and sent to clients as they change, for its stick and holograms (CockpitEffect)
 * as everyone sees them.
 */
class CockpitBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(RelativityBlocks.COCKPIT_ENTITY.get(), pos, state) {
	val move = Vector3f()
	val turn = Vector3f()
	var dampeners = true
		private set

	override fun addTo(parts: ShipParts) {
		parts.cockpits++
	}

	/** Its pilot's [input] now (server); clients told when it's moved a twentieth or the dampeners flipped. */
	fun show(input: PilotInput) {
		val newMove = Vector3f(input.move.x.toFloat(), input.move.y.toFloat(), input.move.z.toFloat())
		val newTurn = Vector3f(input.turn.x.toFloat(), input.turn.y.toFloat(), input.turn.z.toFloat())
		if (newMove.distance(move) < 0.05f && newTurn.distance(turn) < 0.05f && input.dampeners == dampeners) return
		move.set(newMove); turn.set(newTurn); dampeners = input.dampeners
		level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.putFloat("mx", move.x); tag.putFloat("my", move.y); tag.putFloat("mz", move.z)
		tag.putFloat("tx", turn.x); tag.putFloat("ty", turn.y); tag.putFloat("tz", turn.z)
		tag.putBoolean("dampeners", dampeners)
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (!tag.contains("mx")) return
		move.set(tag.getFloat("mx"), tag.getFloat("my"), tag.getFloat("mz"))
		turn.set(tag.getFloat("tx"), tag.getFloat("ty"), tag.getFloat("tz"))
		dampeners = tag.getBoolean("dampeners")
	}
}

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
class ThrusterBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(RelativityBlocks.THRUSTER_ENTITY.get(), pos, state) {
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

/**
 * A gyroscope (a control moment gyro): turns its ship toward its pilot's turn (or holds it still), with up to the
 * config's torque. Drawn whole by its Flare effect (GyroscopeEffect).
 */
class GyroscopeBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = GyroscopeBlockEntity(pos, state)

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) Copycat.dropStyle(level, pos)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		Copycat.use(stack, level, pos, player, hand) ?: super.useItemOn(stack, state, level, pos, player, hand, hit)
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

/**
 * Styling flight parts as other blocks, as Create's copycats: a full solid block used on one (any of its spaces) is
 * taken in and its casing drawn in that block's texture; used again sneaking with an empty hand, the block's given
 * back. A part keeps its own look otherwise (thruster bells, flames, glass...).
 */
object Copycat {
	/** [stack] used on the part at [pos] by [player]: styled or unstyled, or null if it's not for this. */
	fun use(stack: ItemStack, level: Level, pos: BlockPos, player: Player, hand: InteractionHand): ItemInteractionResult? {
		val part = level.getBlockEntity(pos) as? FlightPartBlockEntity ?: return null
		if (stack.isEmpty && player.isShiftKeyDown) {
			val old = part.material ?: return null
			if (!level.isClientSide) {
				if (!player.isCreative) player.inventory.placeItemBackInInventory(ItemStack(old.block))
				part.style(null)
				level.playSound(null, pos, old.soundType.breakSound, SoundSource.BLOCKS, 1f, 1f)
			}
			return ItemInteractionResult.sidedSuccess(level.isClientSide)
		}
		val state = ((stack.item as? BlockItem)?.block ?: return null).defaultBlockState()
		if (!fits(state, level, pos) || state == part.material) return null
		if (!level.isClientSide) {
			if (!player.isCreative) {
				stack.shrink(1)
				part.material?.let { player.inventory.placeItemBackInInventory(ItemStack(it.block)) }
			}
			part.style(state)
			level.playSound(null, pos, state.soundType.placeSound, SoundSource.BLOCKS, 1f, 1f)
		}
		return ItemInteractionResult.sidedSuccess(level.isClientSide)
	}

	/** Whether [state] can style a part: a plain full solid block (no block entity, drawn as a model). */
	private fun fits(state: BlockState, level: Level, pos: BlockPos): Boolean =
		state.isCollisionShapeFullBlock(level, pos) && !state.hasBlockEntity() && state.renderShape == RenderShape.MODEL

	/** Drops the block the part at [pos] is styled as (it's being broken). */
	fun dropStyle(level: Level, pos: BlockPos) {
		val old = (level.getBlockEntity(pos) as? FlightPartBlockEntity)?.material ?: return
		Block.popResource(level, pos, ItemStack(old.block))
	}
}
