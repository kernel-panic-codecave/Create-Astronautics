package net.kernelpanicsoft.astronautics.content.warp

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import net.createmod.catnip.math.VecHelper
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.physics.WarpPower
import net.kernelpanicsoft.astronautics.physics.WarpScale
import net.kernelpanicsoft.astronautics.sable.ShipWarp
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.items.IItemHandler
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A warp drive's core ([WarpDrive]), or a [compact] drive, whole in one block. */
class WarpCoreBlock(properties: Properties, val compact: Boolean) : Block(properties), IBE<WarpCoreBlockEntity> {
	init {
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH).setValue(BlockStateProperties.AXIS, Direction.Axis.Y).setValue(WarpDrive.TIER, 0))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(BlockStateProperties.FACING, BlockStateProperties.AXIS, WarpDrive.TIER)
	}

	/** Facing away from the one placing it: its front where they look. */
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState = context.nearestLookingDirection.let {
		defaultBlockState().setValue(BlockStateProperties.FACING, it).setValue(BlockStateProperties.AXIS, WarpDrive.axes(it).first())
	}

	// (Drawn whole by its renderer, coils and all: WarpLook.)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
		val core = getBlockEntity(level, pos)
		val slot = WarpCoreBlockEntity.FUELS.indexOfFirst { stack.item === it() }
		if (core == null || slot < 0) return super.useItemOn(stack, state, level, pos, player, hand, hit)
		if (!level.isClientSide) {
			val left = core.fuelled.insertItem(slot, stack.copy(), false)
			if (!player.isCreative) player.setItemInHand(hand, left)
			player.displayClientMessage(Component.translatable("message.astronautics.warp.fuelled", "%.2f".format(core.fuel(0)), "%.2f".format(core.fuel(1))), true)
		}
		return ItemInteractionResult.sidedSuccess(level.isClientSide)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		// (Its coils are blocks again; not when it's moved whole: Sable assembling a ship moves its blocks as a piston would.)
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) {
			// (Whole beads only: one begun's spent.)
			getBlockEntity(level, pos)?.let { core -> for (slot in 0..1) core.fuelled.getStackInSlot(slot).let { if (!it.isEmpty) popResource(level, pos, it) } }
			form(level, WarpDrive.coils(pos, state.getValue(BlockStateProperties.AXIS), state.getValue(WarpDrive.TIER)), false)
		}
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getBlockEntityClass(): Class<WarpCoreBlockEntity> = WarpCoreBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out WarpCoreBlockEntity> = AstronauticsBlocks.WARP_CORE_ENTITY.get()

	internal companion object {
		/** The coils at [places] part of a drive, or not. */
		fun form(level: Level, places: List<BlockPos>, formed: Boolean) {
			for (pos in places) {
				val state = level.getBlockState(pos)
				if (state.block is WarpCoilBlock && state.getValue(WarpDrive.FORMED) != formed) level.setBlock(pos, state.setValue(WarpDrive.FORMED, formed), UPDATE_ALL)
			}
		}
	}
}

class WarpCoreBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : SmartBlockEntity(type, pos, state), IHaveGoggleInformation {
	/** The strongest redstone signal into it or any of its coils (0 to 15). */
	var signal = 0
		private set

	/** The highest warp it's set to run at. */
	lateinit var setting: ScrollValueBehaviour
		private set

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
		setLazyTickRate(10)
		setting = WarpSetting(Component.translatable("astronautics.warp_drive.max_warp"), this, Front()).between(0, WarpDrive.maxTenths(compact))
		setting.value = 10
		behaviours += setting
	}

	/** Whether it's a drive in itself. */
	val compact: Boolean get() = (blockState.block as? WarpCoreBlock)?.compact == true
	val facing: Direction get() = blockState.getValue(BlockStateProperties.FACING)

	/** Which way its column lies, and how many tiers it has each way. */
	val axis: Direction.Axis get() = blockState.getValue(BlockStateProperties.AXIS)
	val tier: Int get() = blockState.getValue(WarpDrive.TIER)

	/** Whether there's a drive to run. */
	val formed: Boolean get() = compact || tier > 0

	/** The highest warp it runs at ([setting]), 0 with no drive. */
	val maxWarp: Double get() = if (formed) setting.value / 10.0 else 0.0

	/** The highest warp it gets the ship it's aboard to, by its power and how big that is ([WarpPower.reaches]); 10 where there's none. */
	var reach = WarpDrive.TOP.toDouble()
		private set

	/** How far up its ship's panels have it (0 to 1), and when they last said. */
	private var asked = 0f
	private var askedAt = 0L

	/** How many beads it has in it of each it runs on ([FUELS]: exotic matter, degenerate), those it's on among them; and what's been told of that. */
	private val held = DoubleArray(2)
	private val told = DoubleArray(2)
	fun fuel(slot: Int): Double = held[slot]

	/** Whether there's what it runs on in it: some of each. */
	val runs: Boolean get() = held.all { it > 0.0 } || AstronauticsConfig.Server.Flight.warpFuel <= 0.0

	private fun hold(slot: Int, beads: Double) {
		held[slot] = if (beads < 1e-9) 0.0 else beads
		setChanged()
		if (abs(held[slot] - told[slot]) > TOLD || (held[slot] == 0.0) != (told[slot] == 0.0)) {
			held.copyInto(told)
			if (level?.isClientSide == false) sendData()
		}
	}

	/** Full of both. */
	fun fill() = held.indices.forEach { hold(it, HOLDS.toDouble()) }

	/** As beads are put in it, by hand or by pipe: they don't come out again. */
	val fuelled = object : IItemHandler {
		override fun getSlots() = held.size
		override fun getStackInSlot(slot: Int): ItemStack = held[slot].toInt().let { if (it > 0) ItemStack(FUELS[slot](), it) else ItemStack.EMPTY }
		override fun getSlotLimit(slot: Int) = HOLDS
		override fun isItemValid(slot: Int, stack: ItemStack) = stack.item === FUELS[slot]()
		override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack = ItemStack.EMPTY

		override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack {
			if (stack.isEmpty || !isItemValid(slot, stack)) return stack
			val taken = minOf(stack.count, (HOLDS - held[slot]).toInt())
			if (taken <= 0) return stack
			if (!simulate) hold(slot, held[slot] + taken)
			return stack.copyWithCount(stack.count - taken)
		}
	}

	// (Only one carrying its ship runs on anything: ShipWarp.)
	override fun tick() {
		super.tick()
		val level = level ?: return
		if (level.isClientSide || !formed || signal == 0 && asked <= 0f || warp <= 0.0) return
		val takes = WarpPower.takes(power, warp, reach) / 20.0 * AstronauticsConfig.Server.Flight.warpFuel
		if (takes > 0.0 && ShipWarp.drives(level).any { it.core === this }) for (slot in held.indices) hold(slot, held[slot] - takes)
	}

	/** How much power it has (one tier's, 1). */
	val power: Double get() = if (compact) WarpPower.COMPACT else WarpPower.of(tier)

	/** The warp it runs at now, by redstone or its ship's panels, whichever has it higher: from nothing to [maxWarp], as far as it [reach]es. */
	val warp: Double get() = min(maxWarp * max(signal / 15.0, asked.toDouble()), reach)

	/** Its ship's panels have it [share] (0 to 1) of the way up. */
	fun ask(share: Float) {
		val level = level ?: return
		askedAt = level.gameTime
		if (abs(share - asked) < 0.005f && (share > 0f) == (asked > 0f)) return
		asked = share
		sendData()
	}

	/** [warp] as a multiple of c. */
	val speed: Double get() = WarpScale.speed(warp)

	// (Known as soon as it's loaded: on a ship just made, its first tick can be a while coming.)
	override fun onLoad() {
		super.onLoad()
		level?.let { WarpDrive.load(it, worldPosition) }
	}

	override fun initialize() {
		super.initialize()
		level?.let { WarpDrive.load(it, worldPosition) }
	}

	override fun remove() {
		super.remove()
		level?.let { WarpDrive.unload(it, worldPosition) }
	}

	override fun lazyTick() {
		super.lazyTick()
		val level = level ?: return
		if (level.isClientSide) return
		if (!compact) {
			val (lies, tiers) = WarpDrive.built(level, worldPosition, facing)
			val coils = WarpDrive.coils(worldPosition, lies, tiers)
			if (tiers != tier || tiers > 0 && lies != axis) {
				WarpCoreBlock.form(level, WarpDrive.coils(worldPosition, axis, tier) - coils.toSet(), false)
				level.setBlock(worldPosition, blockState.setValue(WarpDrive.TIER, tiers).setValue(BlockStateProperties.AXIS, if (tiers > 0) lies else axis), Block.UPDATE_ALL)
			}
			WarpCoreBlock.form(level, coils, true)
		}
		val strongest = if (formed) (WarpDrive.coils(worldPosition, axis, tier) + worldPosition).maxOf { level.getBestNeighborSignal(it) } else 0
		if (asked > 0f && level.gameTime - askedAt > ASKED_FOR) ask(0f)
		val reaches = ShipWarp.reach(this) ?: WarpDrive.TOP.toDouble()
		// (Those aboard told, one that'd run but for want of fuel.)
		if (!runs && warp > 0.0 && level.gameTime / 11 % 4 == 0L) ShipWarp.aboard(this)?.let { ship ->
			val at = ship.logicalPose().position().let { Vec3(it.x(), it.y(), it.z()) }
			for (player in level.players()) if (player.position().distanceTo(at) < NEAR) player.displayClientMessage(Component.translatable("message.astronautics.warp.dry"), true)
		}
		if (strongest != signal || abs(reaches - reach) > 0.01) {
			signal = strongest
			reach = reaches
			sendData()
		}
	}

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		tag.putInt("Signal", signal)
		tag.putDouble("Reach", reach)
		tag.putDouble("Exotic", held[0])
		tag.putDouble("Degenerate", held[1])
		if (clientPacket) tag.putFloat("Asked", asked)
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		signal = tag.getInt("Signal")
		held[0] = tag.getDouble("Exotic")
		held[1] = tag.getDouble("Degenerate")
		if (tag.contains("Reach")) reach = tag.getDouble("Reach")
		if (clientPacket) asked = tag.getFloat("Asked")
	}

	override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
		fun add(colour: ChatFormatting, key: String, vararg values: Any) = tooltip.add(Component.literal("     ").append(Component.translatable("astronautics.warp_drive.$key", *values).withStyle(colour)))
		tooltip.add(Component.literal("    ").append(blockState.block.name))
		if (!formed) return add(ChatFormatting.GRAY, "not_built")
		if (!compact) add(ChatFormatting.GRAY, "tiers", tier, WarpDrive.TIERS)
		if (reach < WarpDrive.TOP) add(ChatFormatting.AQUA, "reach", "%.1f".format(reach))
		if (AstronauticsConfig.Server.Flight.warpFuel > 0.0) add(if (runs) ChatFormatting.AQUA else ChatFormatting.RED, "fuel", "%.2f".format(held[0]), "%.2f".format(held[1]), HOLDS)
		add(ChatFormatting.GOLD, "now", "%.1f".format(warp))
		return true
	}

	companion object {
		/** What it runs on, some of each at once. */
		internal val FUELS: List<() -> Item> = listOf({ AstronauticsBlocks.EXOTIC_MATTER.get() }, { AstronauticsBlocks.DEGENERATE_MATTER.get() })

		/** How many beads of each it takes, and how much of one goes before it's told of. */
		const val HOLDS = 16
		private const val TOLD = 0.01

		/** How near a ship's middle one is to be told of it (blocks). */
		private const val NEAR = 128.0

		/** How long what a panel asked for holds (ticks), with nothing more said. */
		private const val ASKED_FOR = 20
	}

	/** Its setting's value box, in the frame on its front. */
	private inner class Front : ValueBoxTransform.Sided() {
		override fun getSouthLocation(): Vec3 = VecHelper.voxelSpace(8.0, 8.0, 15.5)

		override fun isSideActive(state: BlockState, direction: Direction): Boolean = direction == state.getValue(BlockStateProperties.FACING)

		override fun getLocalOffset(level: LevelAccessor, pos: BlockPos, state: BlockState): Vec3 {
			fromSide(state.getValue(BlockStateProperties.FACING))
			return super.getLocalOffset(level, pos, state)
		}

		override fun rotate(level: LevelAccessor, pos: BlockPos, state: BlockState, ms: PoseStack) {
			fromSide(state.getValue(BlockStateProperties.FACING))
			super.rotate(level, pos, state, ms)
		}
	}
}
