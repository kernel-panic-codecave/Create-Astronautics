package net.kernelpanicsoft.astronautics.content.gravity

import com.google.common.collect.ImmutableList
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.content.kinetics.base.IRotate
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsFormatter
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.SubLevel
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightPart
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

/**
 * The gravity generator: a heavy ball in turning rings, on the side it stands on ([FACING]: away from that), a shaft into its middle. Aboard a ship, turned fast
 * enough, it gives everything in the box over it the way down to where it stands ([ShipGravity]). A redstone signal stops it.
 */
class GravityGeneratorBlock(properties: Properties) : DirectionalKineticBlock(properties), IBE<GravityGeneratorBlockEntity> {
	init {
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP).setValue(POWERED, false))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) = super.createBlockStateDefinition(builder.add(POWERED))

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun getRotationAxis(state: BlockState): Direction.Axis = state.getValue(FACING).axis
	override fun hasShaftTowards(world: LevelReader, pos: BlockPos, state: BlockState, face: Direction): Boolean = face == state.getValue(FACING).opposite
	override fun getMinimumRequiredSpeedLevel(): IRotate.SpeedLevel = IRotate.SpeedLevel.MEDIUM

	// (On the shaft that's there for it, or on what it's put on.)
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
		defaultBlockState().setValue(FACING, getPreferredFacing(context)?.opposite ?: context.clickedFace).setValue(POWERED, context.level.hasNeighborSignal(context.clickedPos))

	override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos, moved: Boolean) {
		super.neighborChanged(state, level, pos, block, from, moved)
		if (level.isClientSide) return
		val powered = level.hasNeighborSignal(pos)
		if (powered != state.getValue(POWERED)) level.setBlock(pos, state.setValue(POWERED, powered), UPDATE_CLIENTS)
	}

	// (A switch thrown isn't another block to its shaft.)
	override fun areStatesKineticallyEquivalent(old: BlockState, new: BlockState): Boolean = old.block === new.block && old.getValue(FACING) == new.getValue(FACING)

	override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
		lines += Component.translatable("tooltip.astronautics.gravity_generator").withStyle(ChatFormatting.GRAY)
	}

	override fun getBlockEntityClass(): Class<GravityGeneratorBlockEntity> = GravityGeneratorBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out GravityGeneratorBlockEntity> = AstronauticsBlocks.GRAVITY_GENERATOR_ENTITY.get()

	companion object {
		val POWERED = BlockStateProperties.POWERED!!
	}
}

/** A gravity generator's state: its field, as it's set ([setting]). */
class GravityGeneratorBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : KineticBlockEntity(type, pos, state), FlightPart {
	lateinit var setting: GravitySetting
		private set

	val up: Direction get() = blockState.getValue(DirectionalKineticBlock.FACING)
	val strength: Double get() = setting[GravitySetting.STRENGTH] / GravitySetting.WHOLE

	/** Whether it's turned as it must be, and not switched off: its field's there if it's aboard a ship. */
	val running: Boolean get() = getSpeed() != 0f && isSpeedRequirementFulfilled && !blockState.getValue(GravityGeneratorBlock.POWERED) && strength > 0.0

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
		super.addBehaviours(behaviours)
		setting = GravitySetting(Component.translatable("astronautics.gravity_generator"), this, Side()) { loaded() }
		behaviours += setting
	}

	/** The box its field fills (or would): from the side it stands on, [GravitySetting.HEIGHT] up, and as far each way across from its middle. */
	fun box(): AABB {
		val middle = Vec3.atCenterOf(blockPos).add(Vec3.atLowerCornerOf(up.normal).scale(-0.5))
		val across = Direction.Axis.entries.filter { it != up.axis }
		fun half(axis: Direction.Axis) = when (axis) {
			across[0] -> setting[GravitySetting.WIDTH] / 2.0
			across[1] -> setting[GravitySetting.LENGTH] / 2.0
			else -> 0.0
		}
		val side = Vec3(half(Direction.Axis.X), half(Direction.Axis.Y), half(Direction.Axis.Z))
		return AABB(middle.subtract(side), middle.add(side)).expandTowards(Vec3.atLowerCornerOf(up.normal).scale(setting[GravitySetting.HEIGHT].toDouble()))
	}

	/** Its field now, if it has one. */
	fun field(): ShipGravity.Field? {
		if (isRemoved || !running) return null
		val ship = Sable.HELPER.getContaining(this) as? SubLevel ?: return null
		return if (ship.isRemoved) null else ShipGravity.Field(ship, blockPos, box(), up, strength)
	}

	/** Its load on its shafts, as it's set now. */
	private fun loaded() {
		if (level?.isClientSide == false && hasNetwork()) orCreateNetwork.updateStressFor(this, calculateStressApplied())
	}

	override fun calculateStressApplied(): Float {
		val volume = setting[GravitySetting.WIDTH].toDouble() * setting[GravitySetting.LENGTH] * setting[GravitySetting.HEIGHT]
		return (volume / 1000.0 * strength * AstronauticsConfig.Server.Flight.gravityStress).toFloat().also { lastStressApplied = it }
	}

	override fun initialize() {
		super.initialize()
		level?.let { Flight.load(it, worldPosition) }
	}

	override fun invalidate() {
		super.invalidate()
		level?.let { Flight.unload(it, worldPosition) }
	}

	override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
		tooltip.add(Component.literal("    ").append(blockState.block.name))
		fun line(key: String, colour: ChatFormatting, vararg said: Any) = tooltip.add(Component.literal("     ").append(Component.translatable("astronautics.gravity_generator.$key", *said).withStyle(colour)))
		line("field", if (running) ChatFormatting.AQUA else ChatFormatting.GRAY, setting[GravitySetting.WIDTH], setting[GravitySetting.LENGTH], setting[GravitySetting.HEIGHT], GravitySetting.strength(setting[GravitySetting.STRENGTH]))
		if (Sable.HELPER.getContaining(this) == null) line("no_ship", ChatFormatting.GOLD)
		else if (blockState.getValue(GravityGeneratorBlock.POWERED)) line("off", ChatFormatting.GOLD)
		super.addToGoggleTooltip(tooltip, isPlayerSneaking)
		return true
	}

	/** Its settings' box, on the foot of each side of it. */
	private class Side : ValueBoxTransform.Sided() {
		override fun getSouthLocation(): Vec3 = Vec3.ZERO

		override fun getLocalOffset(level: LevelAccessor, pos: BlockPos, state: BlockState): Vec3 =
			Vec3(0.5, 0.5, 0.5).add(Vec3.atLowerCornerOf(side.normal).scale(8.2 / 16)).add(Vec3.atLowerCornerOf(state.getValue(DirectionalKineticBlock.FACING).normal).scale(-6.4 / 16))

		override fun isSideActive(state: BlockState, direction: Direction): Boolean = direction.axis != state.getValue(DirectionalKineticBlock.FACING).axis
	}
}

/**
 * A gravity generator's settings, a row each on one of Create's boards: how wide, long and high its field is (blocks), and how strong (64ths of Earth's pull). In
 * the box, its strength. [changed] as any is set.
 */
class GravitySetting(label: Component, be: SmartBlockEntity, slot: ValueBoxTransform, private val changed: () -> Unit) : ScrollValueBehaviour(label, be, slot) {
	private val values = intArrayOf(16, 16, 8, WHOLE.toInt())
	private var last = STRENGTH

	init {
		between(0, MOST)
	}

	operator fun get(row: Int): Int = values[row]

	operator fun set(row: Int, value: Int) {
		if (row !in values.indices) return
		values[row] = value.coerceIn(if (row == STRENGTH) 0 else 1, MOST)
		last = row
		changed()
		blockEntity.setChanged()
		blockEntity.sendData()
	}

	override fun formatValue(): String = strength(values[STRENGTH])

	override fun createBoard(player: Player, hitResult: BlockHitResult): ValueSettingsBoard =
		ValueSettingsBoard(label, MOST, 8, ImmutableList.copyOf<Component>(ROWS.map { Component.translatable("astronautics.gravity_generator.$it") }),
			ValueSettingsFormatter { Component.literal(if (it.row() == STRENGTH) strength(it.value()) else maxOf(1, it.value()).toString()) })

	override fun getValueSettings() = ValueSettings(last, values[last])

	override fun setValueSettings(player: Player, setting: ValueSettings, ctrlDown: Boolean) {
		if (setting.row() !in values.indices || values[setting.row()] == setting.value()) return
		set(setting.row(), setting.value())
		playFeedbackSound(this)
	}

	override fun write(nbt: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(nbt, registries, clientPacket)
		nbt.putIntArray("Field", values)
		nbt.putInt("Row", last)
	}

	override fun read(nbt: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(nbt, registries, clientPacket)
		nbt.getIntArray("Field").takeIf { it.size == values.size }?.copyInto(values)
		last = nbt.getInt("Row").coerceIn(values.indices)
	}

	// (A clipboard carries all of them.)
	override fun writeToClipboard(registries: HolderLookup.Provider, tag: CompoundTag, side: Direction): Boolean {
		tag.putIntArray("Field", values)
		return true
	}

	override fun readFromClipboard(registries: HolderLookup.Provider, tag: CompoundTag, player: Player, side: Direction, simulate: Boolean): Boolean {
		val from = tag.getIntArray("Field").takeIf { it.size == values.size } ?: return false
		if (!simulate) from.forEachIndexed { row, value -> set(row, value) }
		return true
	}

	companion object {
		const val WIDTH = 0
		const val LENGTH = 1
		const val HEIGHT = 2
		const val STRENGTH = 3

		/** As far as any goes; and what strength is Earth's. */
		private const val MOST = 64
		const val WHOLE = 64.0
		private val ROWS = listOf("width", "length", "height", "strength")

		fun strength(value: Int): String = "%.2f g".format(value / WHOLE)
	}
}
