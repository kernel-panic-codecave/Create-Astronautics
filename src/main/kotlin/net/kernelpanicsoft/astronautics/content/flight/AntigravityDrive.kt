package net.kernelpanicsoft.astronautics.content.flight

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock
import com.simibubi.create.foundation.block.IBE
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.abs

/**
 * What a ship's antigravity drives do (docs/space.md: the antigravity drive): end stone's own lift, spun up. Switched on, they carry its weight, up to
 * what they can by how fast they're turned; its pilot's up and down raise and lower it slowly.
 */
object Antigravity {
	/** How fast a ship's raised or lowered on its drives alone (blocks a second). */
	const val CLIMBS = 8.0

	/**
	 * How hard a ship's held up (an acceleration) where it's pulled down by [gravity], going up at [rising], its pilot wanting it to at [wanted]: brought to that in
	 * [time] seconds, or, its engines [pushed] up or down, only carried. Never pulled down, nor harder than its drives can ([most]).
	 */
	fun carries(gravity: Double, rising: Double, wanted: Double, pushed: Boolean, time: Double, most: Double): Double =
		(if (pushed) gravity else gravity + (wanted - rising) / time).coerceIn(0.0, most)
}

/** An antigravity drive, [compact] (one block) or not. */
interface AntigravityDrive {
	val compact: Boolean

	/** Which way its model's up is: from its shaft's end. */
	fun up(state: BlockState): Direction
}

/**
 * The antigravity drive: a wheel of end stone spun between two octagons of casing, three blocks across and two high, turned by a shaft in the middle of
 * the side it stands on ([FACING]: away from that).
 */
class AntigravityDriveBlock(properties: Properties) : DirectionalKineticBlock(properties), IBE<AntigravityDriveBlockEntity>, MultiblockMain, AntigravityDrive {
	override val compact = false
	override fun up(state: BlockState): Direction = state.getValue(FACING)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun getRotationAxis(state: BlockState): Direction.Axis = state.getValue(FACING).axis
	override fun hasShaftTowards(world: LevelReader, pos: BlockPos, state: BlockState, face: Direction): Boolean = face == state.getValue(FACING).opposite

	override fun footprint(state: BlockState): Footprint = Footprint.DRUM
	override fun facing(state: BlockState): Direction = state.getValue(FACING)

	// (On the shaft that's there for it, or on what it's put on.)
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
		defaultBlockState().setValue(FACING, getPreferredFacing(context)?.opposite ?: context.clickedFace).takeIf { fits(context.level, context.clickedPos, it) }

	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		if (!level.isClientSide) build(level, pos, state)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) unbuild(level, pos, state)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
		lines += Component.translatable("tooltip.astronautics.antigravity").withStyle(ChatFormatting.GRAY)
	}

	override fun getBlockEntityClass(): Class<AntigravityDriveBlockEntity> = AntigravityDriveBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out AntigravityDriveBlockEntity> = AstronauticsBlocks.ANTIGRAVITY_DRIVE_ENTITY.get()
}

/** The one-block antigravity drive, for small ships: a smaller wheel, its shaft right through it. */
class CompactAntigravityDriveBlock(properties: Properties) : RotatedPillarKineticBlock(properties), IBE<AntigravityDriveBlockEntity>, AntigravityDrive {
	override val compact = true
	override fun up(state: BlockState): Direction = Direction.get(Direction.AxisDirection.POSITIVE, state.getValue(AXIS))
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun getRotationAxis(state: BlockState): Direction.Axis = state.getValue(AXIS)
	override fun hasShaftTowards(world: LevelReader, pos: BlockPos, state: BlockState, face: Direction): Boolean = face.axis == state.getValue(AXIS)

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
		defaultBlockState().setValue(AXIS, getPreferredAxis(context) ?: context.clickedFace.axis)

	override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
		lines += Component.translatable("tooltip.astronautics.antigravity").withStyle(ChatFormatting.GRAY)
	}

	override fun getBlockEntityClass(): Class<AntigravityDriveBlockEntity> = AntigravityDriveBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out AntigravityDriveBlockEntity> = AstronauticsBlocks.ANTIGRAVITY_DRIVE_ENTITY.get()
}

/** An antigravity drive's state: how much it can hold up now ([lift], a force) by how fast it's turned, and how much of that it's holding ([effort], 0..1: it shines by it). */
class AntigravityDriveBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : KineticBlockEntity(type, pos, state), FlightPart {
	val compact: Boolean get() = (blockState.block as? AntigravityDrive)?.compact ?: true

	/** The most it holds up, turned as fast as can be. */
	private val most: Double get() = if (compact) AstronauticsConfig.Server.Flight.compactLift else AstronauticsConfig.Server.Flight.antigravityLift

	val lift: Double get() = most * abs(getSpeed()) / FASTEST

	var effort = 0f
		private set
	private var sent = 0f

	/** Set by the flight physics each step; clients told when it's moved a twentieth. */
	fun carry(share: Double) {
		effort = share.toFloat().coerceIn(0f, 1f)
		if (abs(effort - sent) > 0.05f || effort == 0f && sent != 0f) {
			sent = effort
			sendData()
		}
	}

	override fun addTo(parts: ShipParts) {
		parts.antigravity += this
	}

	override fun initialize() {
		super.initialize()
		level?.let { Flight.load(it, worldPosition) }
	}

	override fun invalidate() {
		super.invalidate()
		level?.let { Flight.unload(it, worldPosition) }
	}

	override fun calculateStressApplied(): Float = (if (compact) COMPACT_IMPACT else IMPACT).also { lastStressApplied = it }

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		if (clientPacket) tag.putFloat("Effort", sent)
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		if (clientPacket) effort = tag.getFloat("Effort")
	}

	override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
		tooltip.add(Component.literal("    ").append(blockState.block.name))
		tooltip.add(Component.literal("     ").append(Component.translatable("astronautics.antigravity.lift", "%.0f".format(lift / EARTHS), "%.0f".format(most / EARTHS)).withStyle(if (lift > 0.0) ChatFormatting.AQUA else ChatFormatting.GRAY)))
		super.addToGoggleTooltip(tooltip, isPlayerSneaking)
		return true
	}

	private companion object {
		/** As fast as anything's turned (turns a minute). */
		const val FASTEST = 256.0

		/** How hard each is to turn (stress units at a turn a minute). */
		const val IMPACT = 48f
		const val COMPACT_IMPACT = 8f

		/** The Overworld's pull (blocks a second squared), that what it carries is told by. */
		const val EARTHS = 11.0
	}
}
