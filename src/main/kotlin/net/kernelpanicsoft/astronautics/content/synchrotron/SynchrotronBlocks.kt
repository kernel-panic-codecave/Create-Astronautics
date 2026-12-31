package net.kernelpanicsoft.astronautics.content.synchrotron

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.content.kinetics.base.KineticBlock
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.items.IItemHandler
import net.neoforged.neoforge.items.ItemStackHandler
import kotlin.math.abs

/** A synchrotron's chamber ([Synchrotron]), its ring's middle the way it faces: what presses the beads, and all there is of the ring. */
class SynchrotronChamberBlock(properties: Properties) : Block(properties), IBE<SynchrotronChamberBlockEntity> {
	init {
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(BlockStateProperties.HORIZONTAL_FACING)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState = defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.horizontalDirection)

	// (Drawn by its renderer, its ring with it: SynchrotronLook.)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
		val chamber = getBlockEntity(level, pos) ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
		if (Synchrotron.worth(stack) == 0) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
		if (!level.isClientSide) {
			val left = chamber.items.insertItem(SynchrotronChamberBlockEntity.METAL, stack.copy(), false)
			if (!player.isCreative) player.setItemInHand(hand, left)
		}
		return ItemInteractionResult.sidedSuccess(level.isClientSide)
	}

	/** Its beads taken out by hand. */
	override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
		val chamber = getBlockEntity(level, pos) ?: return InteractionResult.PASS
		if (!player.mainHandItem.isEmpty || chamber.items.getStackInSlot(SynchrotronChamberBlockEntity.BEADS).isEmpty) return InteractionResult.PASS
		if (!level.isClientSide) {
			player.inventory.placeItemBackInInventory(chamber.items.getStackInSlot(SynchrotronChamberBlockEntity.BEADS))
			chamber.items.setStackInSlot(SynchrotronChamberBlockEntity.BEADS, ItemStack.EMPTY)
		}
		return InteractionResult.sidedSuccess(level.isClientSide)
	}

	override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
		if (!level.isClientSide && player.isCreative) getBlockEntity(level, pos)?.let { Synchrotron.undo(level, it, pos, false) }
		return super.playerWillDestroy(level, pos, state, player)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		// (Not when it's moved whole: Sable assembling a ship moves its blocks as a piston would.)
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) getBlockEntity(level, pos)?.let { chamber ->
			Synchrotron.undo(level, chamber, pos, true)
			for (slot in 0 until chamber.items.slots) popResource(level, pos, chamber.items.getStackInSlot(slot))
		}
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getBlockEntityClass(): Class<SynchrotronChamberBlockEntity> = SynchrotronChamberBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out SynchrotronChamberBlockEntity> = AstronauticsBlocks.SYNCHROTRON_CHAMBER_ENTITY.get()
}

/**
 * A synchrotron's working: its cavities, the faster they're turned, bring its beam up ([beam]); that presses the metal it's fed into beads, the
 * wider its ring the faster.
 */
class SynchrotronChamberBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : SmartBlockEntity(type, pos, state), IHaveGoggleInformation, BeamRing {
	override val at: BlockPos get() = worldPosition

	/** How far its ring's middle is from it (blocks), or 0 with none laid. */
	override var radius = 0
		private set

	/** How hard its cavities are turned, 0..1: all three at Create's top speed. */
	var power = 0f
		private set

	/** How far up its beam is, 0..1. */
	override var beam = 0f
		private set

	/** How far on its next bead is, 0..1. */
	var progress = 0f
		private set

	/** How many ingots' worth of metal it's taken in for the next bead. */
	var fed = 0
		private set

	override val facing: Direction get() = blockState.getValue(BlockStateProperties.HORIZONTAL_FACING)

	val items = object : ItemStackHandler(2) {
		override fun isItemValid(slot: Int, stack: ItemStack): Boolean = slot == METAL && Synchrotron.worth(stack) > 0

		override fun onContentsChanged(slot: Int) = notifyUpdate()
	}

	/** What pipes and hoppers have of it: metal in, beads out. */
	val piped = object : IItemHandler by items {
		override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack = if (slot == BEADS) items.extractItem(slot, amount, simulate) else ItemStack.EMPTY
	}

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) = setLazyTickRate(EVERY - 1) // (It waits so many ticks between, and one.)

	private var cells: Set<BlockPos> = emptySet()
	private var cellsFor: Pair<Direction, Int>? = null

	/** The blocks its ring passes through. */
	override fun cells(): Set<BlockPos> {
		val now = facing to radius
		if (now != cellsFor) {
			cells = if (radius > 0) Synchrotron.cells(worldPosition, facing, radius) else emptySet()
			cellsFor = now
		}
		return cells
	}

	/** Which of its cavities it has, of [quarters]: a bit each. */
	var fitted = 0
		private set

	/** Where its cavities go, and those it has. */
	fun quarters(): List<BlockPos> = if (radius > 0) Synchrotron.quarters(worldPosition, facing, radius) else emptyList()
	fun cavities(): List<BlockPos> = quarters().filterIndexed { i, _ -> fitted and (1 shl i) != 0 }

	/** Its ring's laid ([radius]: 0, it's gone), with nothing to drive it yet; and it's [given] a cavity at [at]. */
	internal fun laid(radius: Int) {
		// (Placed only just now, it isn't loaded till the next tick.)
		level?.let { Synchrotron.loaded.load(it, worldPosition) }
		this.radius = radius
		fitted = 0
		power = 0f
		beam = 0f
		missed = 0
		notifyUpdate()
	}

	internal fun given(at: BlockPos) {
		quarters().indexOf(at).takeIf { it >= 0 }?.let { fitted = fitted or (1 shl it) }
		notifyUpdate()
	}

	/** When its beam was last sent into an accelerator (the level's time). */
	private var sent = Long.MIN_VALUE / 2
	override val feeds: Boolean get() = (level?.gameTime ?: 0L) - sent < SENT

	override fun sent() {
		sent = level?.gameTime ?: return
	}

	/** How many times running it's found some of its ring gone. */
	private var missed = 0

	override fun lazyTick() {
		super.lazyTick()
		val level = level ?: return
		if (level.isClientSide || radius == 0) return
		// (Broken unnoticed, while it wasn't loaded; not while it's being moved, a few of its blocks at a time.)
		missed = if (cells().any { level.isLoaded(it) && !Synchrotron.its(level, it) }) missed + 1 else 0
		if (missed > MISSES) return Synchrotron.undo(level, this, worldPosition, true)
		val was = listOf(power, beam, progress)
		val dt = EVERY / 20f
		power = (cavities().sumOf { abs((level.getBlockEntity(it) as? SynchrotronCavityBlockEntity)?.speed ?: 0f).toDouble() } / (TOP * 3)).toFloat().coerceIn(0f, 1f)
		beam += (power - beam).coerceIn(-dt / BUILDS, dt / BUILDS)
		if (beam > 0f && !feeds) work(dt)
		if (was != listOf(power, beam, progress)) notifyUpdate()
	}

	private fun work(dt: Float) {
		while (fed < TAKES) {
			val metal = items.getStackInSlot(METAL)
			val worth = Synchrotron.worth(metal)
			if (worth == 0) return
			metal.shrink(1)
			fed += worth
			setChanged()
		}
		if (items.getStackInSlot(BEADS).count >= AstronauticsBlocks.DEGENERATE_MATTER.get().defaultMaxStackSize) return
		progress += beam * dt * radius / SLOW
		if (progress < 1f) return
		progress = 0f
		fed -= TAKES
		items.setStackInSlot(BEADS, items.getStackInSlot(BEADS).let { if (it.isEmpty) ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get()) else it.copyWithCount(it.count + 1) })
	}

	// (Known as soon as it's loaded: on a ship just made, its first tick can be a while coming.)
	override fun onLoad() {
		super.onLoad()
		level?.let { Synchrotron.loaded.load(it, worldPosition) }
	}

	override fun onChunkUnloaded() {
		super.onChunkUnloaded()
		level?.let { Synchrotron.loaded.unload(it, worldPosition) }
	}

	override fun remove() {
		super.remove()
		level?.let { Synchrotron.loaded.unload(it, worldPosition) }
	}

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		tag.putInt("Radius", radius)
		tag.putInt("Cavities", fitted)
		tag.putFloat("Power", power)
		tag.putFloat("Beam", beam)
		tag.putFloat("Progress", progress)
		tag.putInt("Fed", fed)
		tag.put("Items", items.serializeNBT(registries))
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		radius = tag.getInt("Radius")
		fitted = tag.getInt("Cavities")
		power = tag.getFloat("Power")
		beam = tag.getFloat("Beam")
		progress = tag.getFloat("Progress")
		fed = tag.getInt("Fed")
		items.deserializeNBT(registries, tag.getCompound("Items"))
	}

	override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
		fun line(key: String, vararg values: Any): MutableComponent = Component.translatable("astronautics.synchrotron.$key", *values)
		fun add(text: MutableComponent, colour: ChatFormatting) = tooltip.add(Component.literal("     ").append(text.withStyle(colour)))
		tooltip.add(Component.literal("    ").append(line("title")))
		if (radius == 0) return add(line("not_laid"), ChatFormatting.GRAY)
		add(line("across", 2 * radius, cavities().size), ChatFormatting.GRAY)
		add(line("beam", (beam * 100).toInt()), ChatFormatting.AQUA)
		if (beam > 0f) add(line("a_bead", (SLOW / (radius * beam)).toInt()), ChatFormatting.GRAY)
		add(line("fed", minOf(fed, TAKES), TAKES), ChatFormatting.GRAY)
		add(line("beads", items.getStackInSlot(BEADS).count), ChatFormatting.GOLD)
		return true
	}

	companion object {
		const val METAL = 0
		const val BEADS = 1

		/** How many ingots' worth a bead takes. */
		const val TAKES = 36

		/** How many seconds a bead takes at full beam, in a ring one block in radius: a [radius]th of that in a wider one. */
		const val SLOW = 960f

		/** Create's top speed. */
		private const val TOP = 256.0

		/** How long its beam takes to come up (seconds). */
		private const val BUILDS = 20f
		private const val EVERY = 10
		private const val MISSES = 6

		/** How long after its beam was last sent on it's its own again (ticks). */
		private const val SENT = 40L
	}
}

/** What a synchrotron's ring passes through: unseen, drawn by its chamber. */
class SynchrotronRingBlock(properties: Properties) : Block(properties) {
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE
	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPE
	override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean = true
	override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos): Int = 0

	override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState = super.playerWillDestroy(level, pos, state, player).also { broken(level, pos, player) }

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		// (A cavity put in it isn't the end of it.)
		if (!state.`is`(newState.block) && newState.block !is SynchrotronCavityBlock) gone(level, pos, movedByPiston)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader, pos: BlockPos, player: Player): ItemStack = ItemStack(AstronauticsBlocks.SYNCHROTRON_MAGNET.get())

	internal companion object {
		private val SHAPE: VoxelShape = box(0.0, 0.0, 0.0, 16.0, 14.0, 16.0)

		/** The ring through [pos] taken down, by [player]: nothing's dropped for one in creative. */
		fun broken(level: Level, pos: BlockPos, player: Player) {
			if (!level.isClientSide && player.isCreative) Synchrotron.of(level, pos)?.let { Synchrotron.undo(level, it, pos, false) }
		}

		/** The same, whatever broke it; not when it's only moved. */
		fun gone(level: Level, pos: BlockPos, moved: Boolean) {
			if (!level.isClientSide && !moved) Synchrotron.of(level, pos)?.let { Synchrotron.undo(level, it, pos, true) }
		}
	}
}

/** A cavity in a synchrotron's ring, turned by a shaft from above: what its beam's pushed on by. Drawn by the ring's chamber, but for its shaft. */
class SynchrotronCavityBlock(properties: Properties) : KineticBlock(properties), IBE<SynchrotronCavityBlockEntity> {
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun getRotationAxis(state: BlockState): Direction.Axis = Direction.Axis.Y
	override fun hasShaftTowards(world: LevelReader, pos: BlockPos, state: BlockState, face: Direction): Boolean = face == Direction.UP

	override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState = super.playerWillDestroy(level, pos, state, player).also { SynchrotronRingBlock.broken(level, pos, player) }

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block)) SynchrotronRingBlock.gone(level, pos, movedByPiston)
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader, pos: BlockPos, player: Player): ItemStack = ItemStack(AstronauticsBlocks.SYNCHROTRON_CAVITY_ITEM.get())

	override fun getBlockEntityClass(): Class<SynchrotronCavityBlockEntity> = SynchrotronCavityBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out SynchrotronCavityBlockEntity> = AstronauticsBlocks.SYNCHROTRON_CAVITY_ENTITY.get()
}

class SynchrotronCavityBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : KineticBlockEntity(type, pos, state) {
	/** How wide the ring is it's in: the harder it is to turn. */
	private var radius = Synchrotron.LEAST

	internal fun drives(radius: Int) {
		this.radius = radius
		if (hasNetwork()) orCreateNetwork.updateStressFor(this, calculateStressApplied())
		notifyUpdate()
	}

	override fun calculateStressApplied(): Float = (radius * IMPACT).also { lastStressApplied = it }

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		tag.putInt("Radius", radius)
		super.write(tag, registries, clientPacket)
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		// (Before the rest: its network's told how hard it is to turn as that's read.)
		if (tag.contains("Radius")) radius = tag.getInt("Radius")
		super.read(tag, registries, clientPacket)
	}

	private companion object {
		/** How hard it is to turn (stress units at a turn a minute) for each block in its ring's radius. */
		const val IMPACT = 0.5f
	}
}
