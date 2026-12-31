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
import net.minecraft.nbt.DoubleTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.kernelpanicsoft.astronautics.physics.toDegrees
import org.joml.Vector2f
import org.joml.Vector2fc
import org.joml.Vector3d
import org.joml.Vector3dc
import org.joml.Vector3f
import kotlin.math.asin
import kotlin.math.atan2

/**
 * A thruster of [kind]: its nozzle faces [FACING] (placed facing whoever places it: an engine on a ship's back points
 * back at you) and it pushes its ship the other way, at up to its kind's thrust. One of several nozzles (an RCS block)
 * stands on the face it's put on, its nozzles pointing along it.
 */
open class ThrusterBlock(properties: BlockBehaviour.Properties, val kind: ThrusterKind) : DirectionalBlock(properties), EntityBlock, MultiblockMain {
	init {
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
	}

	override fun codec(): MapCodec<out DirectionalBlock> = simpleCodec { ThrusterBlock(it, kind) }

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(FACING)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
		defaultBlockState().setValue(FACING, if (kind.nozzles.size > 1) context.clickedFace else context.nearestLookingDirection.opposite).takeIf { fits(context.level, context.clickedPos, it) }

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = ThrusterBlockEntity(pos, state)

	// (Drawn whole by its renderer: ThrusterRenderer.)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
		if (kind.rcs) RCS_SHAPES.getValue(state.getValue(FACING)) else super.getShape(state, level, pos, context)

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

	private companion object {
		/** An RCS block's space, by its facing: as high as its nozzles, off the face it stands on. */
		val RCS_SHAPES: Map<Direction, VoxelShape> = Direction.entries.associateWith { facing ->
			fun side(d: Direction): Pair<Double, Double> = when (facing) {
				d -> 0.0 to RCS_HEIGHT
				d.opposite -> 1.0 - RCS_HEIGHT to 1.0
				else -> 0.0 to 1.0
			}
			val (x, y, z) = listOf(Direction.EAST, Direction.UP, Direction.SOUTH).map(::side)
			Shapes.box(x.first, y.first, z.first, x.second, y.second, z.second)
		}
		const val RCS_HEIGHT = 12.0 / 16.0
	}
}

/** One of a thruster's nozzles: the [index]th of its kind's. */
class ThrusterNozzle(val thruster: ThrusterBlockEntity, val index: Int) {
	/** Set by the flight physics each step. */
	fun fire(value: Double) = thruster.fire(value, index)

	/** How far it tilts to steer (degrees). */
	val gimbal: Double get() = thruster.kind.gimbal

	/** Tilts it to push along [push] (a unit vector, its ship's frame). */
	fun aim(push: Vector3dc) = thruster.aim(push)
}

/** A thruster's state: how hard each of its nozzles is firing now ([throttle], 0..1), sent to clients (its flames) as it changes. */
class ThrusterBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.THRUSTER_ENTITY.get(), pos, state) {
	val kind: ThrusterKind get() = (blockState.block as? ThrusterBlock)?.kind ?: ThrusterKind.HYDROGEN

	private val throttles = DoubleArray(kind.nozzles.size)
	private val sent = DoubleArray(throttles.size)

	/** Its nozzle's tilt now, from straight out (degrees; its model's frame, facing up): about X, then Z. */
	val tilt: Vector2fc get() = tilted
	private val tilted = Vector2f()
	private val sentTilt = Vector2f()

	/** How hard it's firing: its hardest nozzle. */
	val throttle: Double get() = throttles.max()

	fun throttle(nozzle: Int): Double = throttles[nozzle]

	/** The way its [nozzle]th nozzle points, in its ship's frame. */
	fun nozzleDirection(nozzle: Int): Direction {
		val way = blockState.getValue(DirectionalBlock.FACING).rotation.transform(kind.nozzles[nozzle].step())
		return Direction.getNearest(way.x, way.y, way.z)
	}

	override fun addTo(parts: ShipParts) {
		val pos = worldPosition
		// (It pushes at its footprint's centre.)
		val at = kind.footprint.centre(blockState.getValue(DirectionalBlock.FACING)).add(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
		for (nozzle in throttles.indices) {
			// (Its push is away from its nozzle.)
			val d = nozzleDirection(nozzle).opposite
			parts.thrusters += ShipThruster(ThrusterNozzle(this, nozzle), at, Vector3d(d.stepX.toDouble(), d.stepY.toDouble(), d.stepZ.toDouble()),
				d.axis.ordinal, if (d.axisDirection == Direction.AxisDirection.POSITIVE) 1 else -1, kind.thrust, kind.rcs, kind.propulsion)
		}
	}

	/** Fires its [nozzle]th nozzle: set by the flight physics each step; clients told when it's moved a tenth. */
	fun fire(value: Double, nozzle: Int = 0) {
		throttles[nozzle] = value
		// (Shut down, its nozzle's straight again.)
		if (value == 0.0 && tilted.lengthSquared() > 0f) tilt(0f, 0f)
		if (abs(value - sent[nozzle]) > 0.1 || (value == 0.0 && sent[nozzle] != 0.0)) {
			sent[nozzle] = value
			level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
		}
	}

	/** Tilts its nozzle to push along [push] (a unit vector, its ship's frame), as Gimbals has it; clients told as it moves. */
	fun aim(push: Vector3dc) {
		val way = blockState.getValue(DirectionalBlock.FACING).rotation.conjugate().transform(Vector3f().set(push).negate())
		tilt(toDegrees(atan2(way.z.toDouble(), way.y.toDouble())).toFloat(), toDegrees(-asin(way.x.toDouble().coerceIn(-1.0, 1.0))).toFloat())
	}

	private fun tilt(x: Float, z: Float) {
		tilted.set(x, z)
		if (tilted.distance(sentTilt) > TILT_STEP || (tilted.lengthSquared() == 0f && sentTilt.lengthSquared() != 0f)) {
			sentTilt.set(tilted)
			level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
		}
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		if (kind.gimbal > 0.0) { tag.putFloat("tilt_x", sentTilt.x); tag.putFloat("tilt_z", sentTilt.y) }
		tag.put("throttle", ListTag().apply { for (t in sent) add(DoubleTag.valueOf(t)) })
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("tilt_x")) tilted.set(tag.getFloat("tilt_x"), tag.getFloat("tilt_z"))
		if (tag.contains("throttle")) tag.getList("throttle", Tag.TAG_DOUBLE.toInt()).let { for (i in throttles.indices) throttles[i] = it.getDouble(i) }
	}

	private companion object {
		/** How far its nozzle tilts before clients are told (degrees). */
		const val TILT_STEP = 0.4f
	}
}
