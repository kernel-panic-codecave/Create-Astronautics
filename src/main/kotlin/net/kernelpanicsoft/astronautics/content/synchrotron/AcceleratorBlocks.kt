package net.kernelpanicsoft.astronautics.content.synchrotron

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.foundation.block.IBE
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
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
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.items.IItemHandler
import net.neoforged.neoforge.items.ItemStackHandler
import kotlin.math.roundToInt

/** An accelerator's chamber ([Accelerator]), its ring's middle the way it faces: where its beams meet, the middle of the frame's floor once it's laid. */
class AcceleratorChamberBlock(properties: Properties) : Block(properties), IBE<AcceleratorChamberBlockEntity> {
	init {
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(LAID, false))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(BlockStateProperties.HORIZONTAL_FACING, LAID)
	}

	override fun getStateForPlacement(context: BlockPlaceContext): BlockState = defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.horizontalDirection)

	// (Drawn by its renderer, its ring with it: AcceleratorLook.)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = if (state.getValue(LAID)) AcceleratorRingBlock.LOW else Shapes.block()

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		put(getBlockEntity(level, pos), stack, level, player, hand)

	override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult = taken(getBlockEntity(level, pos), level, player)

	override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
		if (!level.isClientSide && player.isCreative) getBlockEntity(level, pos)?.let { Accelerator.undo(level, it, pos, false) }
		return super.playerWillDestroy(level, pos, state, player)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		// (Not when it's moved whole: Sable assembling a ship moves its blocks as a piston would.)
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) getBlockEntity(level, pos)?.let { chamber ->
			Accelerator.undo(level, chamber, pos, true)
			for (slot in 0 until chamber.items.slots) popResource(level, pos, chamber.items.getStackInSlot(slot))
		}
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getBlockEntityClass(): Class<AcceleratorChamberBlockEntity> = AcceleratorChamberBlockEntity::class.java
	override fun getBlockEntityType(): BlockEntityType<out AcceleratorChamberBlockEntity> = AstronauticsBlocks.ACCELERATOR_CHAMBER_ENTITY.get()

	companion object {
		/** Whether its ring's laid, and the frame's round it. */
		val LAID: BooleanProperty = BooleanProperty.create("laid")

		/** What [player] holds put in [chamber], if it takes it. */
		fun put(chamber: AcceleratorChamberBlockEntity?, stack: ItemStack, level: Level, player: Player, hand: InteractionHand): ItemInteractionResult {
			val slot = listOf(AcceleratorChamberBlockEntity.METAL, AcceleratorChamberBlockEntity.PRESSED).firstOrNull { chamber?.items?.isItemValid(it, stack) == true }
			if (chamber == null || slot == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
			if (!level.isClientSide) {
				val left = chamber.items.insertItem(slot, stack.copy(), false)
				if (!player.isCreative) player.setItemInHand(hand, left)
			}
			return ItemInteractionResult.sidedSuccess(level.isClientSide)
		}

		/** What [chamber]'s made taken out by hand: its exotic matter first. */
		fun taken(chamber: AcceleratorChamberBlockEntity?, level: Level, player: Player): InteractionResult {
			if (chamber == null || !player.mainHandItem.isEmpty) return InteractionResult.PASS
			val slot = listOf(AcceleratorChamberBlockEntity.EXOTIC, AcceleratorChamberBlockEntity.BEADS).firstOrNull { !chamber.items.getStackInSlot(it).isEmpty } ?: return InteractionResult.PASS
			if (!level.isClientSide) {
				player.inventory.placeItemBackInInventory(chamber.items.getStackInSlot(slot))
				chamber.items.setStackInSlot(slot, ItemStack.EMPTY)
			}
			return InteractionResult.sidedSuccess(level.isClientSide)
		}
	}
}

/**
 * An accelerator's working: what's sent into it brings its beam up ([beam]), the wider it is the more it takes; and that makes of what it's given beads of
 * degenerate matter, or exotic matter of those.
 */
class AcceleratorChamberBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : SmartBlockEntity(type, pos, state), IHaveGoggleInformation, BeamRing {
	override val at: BlockPos get() = worldPosition

	override var radius = 0
		private set

	/** How hard what's sent into it pushes ([BeamRing.push], all of them). */
	var sentIn = 0f
		private set

	override var beam = 0f
		private set

	/** How far on what it's making is, 0..1; and whether that's exotic matter. */
	var progress = 0f
		internal set
	var exotic = false
		private set

	/** How many ingots' worth of metal, and beads, it's taken in for the next of either. */
	var metal = 0
		private set
	var beads = 0
		private set

	override val facing: Direction get() = blockState.getValue(BlockStateProperties.HORIZONTAL_FACING)

	val items = object : ItemStackHandler(4) {
		override fun isItemValid(slot: Int, stack: ItemStack): Boolean = when (slot) {
			METAL -> Synchrotron.worth(stack) > 0
			PRESSED -> stack.item === AstronauticsBlocks.DEGENERATE_MATTER.get()
			else -> false
		}

		override fun onContentsChanged(slot: Int) = notifyUpdate()
	}

	/** What pipes and hoppers have of it: what it's given in, what it's made out. */
	val piped = object : IItemHandler by items {
		override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack = if (slot >= BEADS) items.extractItem(slot, amount, simulate) else ItemStack.EMPTY
	}

	override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) = setLazyTickRate(EVERY - 1) // (It waits so many ticks between, and one.)

	override fun cells(): Set<BlockPos> = if (radius > 0) Accelerator.cells(worldPosition, facing, radius) else emptySet()

	/** Which of its places have boosters: a bit each. */
	var fitted = 0
		private set
	val boosters: Int get() = fitted.countOneBits()
	fun places(): List<BlockPos> = if (radius > 0) Accelerator.places(worldPosition, facing, radius) else emptyList()

	/** Whether its [k]th place has a booster: it's put there if [put]. */
	internal fun boosted(k: Int, put: Boolean = true): Boolean {
		if (put) {
			fitted = fitted or (1 shl k)
			notifyUpdate()
		}
		return fitted and (1 shl k) != 0
	}

	/** The rings whose beams are led into it. */
	var fed: List<Accelerator.Feed> = emptyList()
		private set

	internal fun fed(feed: Accelerator.Feed) {
		fed = fed + feed
		notifyUpdate()
	}

	/** Its ring's laid ([radius]: 0, it's gone), with nothing to drive it yet. */
	internal fun laid(radius: Int) {
		// (Placed only just now, it isn't loaded till the next tick.)
		level?.let { Accelerator.loaded.load(it, worldPosition) }
		val was = cells()
		this.radius = radius
		fitted = 0
		fed = emptyList()
		sentIn = 0f
		beam = 0f
		missed = 0
		// (Its frame's blocks pipe for it: what's by them's to ask again.)
		level?.let { level -> for (cell in was + cells()) level.invalidateCapabilities(cell) }
		notifyUpdate()
	}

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
		missed = if (cells().any { level.isLoaded(it) && !Accelerator.its(level, it) }) missed + 1 else 0
		if (missed > MISSES) return Accelerator.undo(level, this, worldPosition, true)
		val was = listOf(sentIn, beam, progress)
		val dt = EVERY / 20f
		sentIn = 0f
		for (feed in fed) {
			val there = worldPosition.offset(feed.off)
			if (!level.isLoaded(there)) continue
			val ring = Accelerator.chamber(level, there) ?: Synchrotron.chamber(level, there)
			if (ring == null || ring.radius != feed.radius || ring.facing != feed.facing) {
				lost(feed)
				continue
			}
			ring.sent()
			sentIn += ring.push
		}
		val most = (sentIn * Accelerator.GAIN * (1f + Accelerator.BOOST * boosters) / radius).coerceIn(0f, 1f)
		beam += (most - beam).coerceIn(-dt / BUILDS, dt / BUILDS)
		if (beam > 0f && !feeds) work(dt)
		if (was != listOf(sentIn, beam, progress)) notifyUpdate()
	}

	/** The times running each ring that feeds it has been found gone: moved with it, they don't all come at once. */
	private val gone = HashMap<Accelerator.Feed, Int>()

	private fun lost(feed: Accelerator.Feed) {
		if (gone.merge(feed, 1, Int::plus)!! <= MISSES) return
		gone -= feed
		fed = fed - feed
		Accelerator.line(feed, facing, radius)?.let { Accelerator.drop(level ?: return, worldPosition.above(), AstronauticsBlocks.BEAM_LINE.get(), Accelerator.lines(it)) }
		notifyUpdate()
	}

	private fun work(dt: Float) {
		val given = items.getStackInSlot(METAL)
		while (metal < TAKES && !given.isEmpty) {
			metal += Synchrotron.worth(given)
			given.shrink(1)
			setChanged()
		}
		val pressed = items.getStackInSlot(PRESSED)
		while (beads < PRESSES && !pressed.isEmpty) {
			pressed.shrink(1)
			beads++
			setChanged()
		}
		// (Exotic matter if it can be made: only a beam hard enough does.)
		val now = beads >= PRESSES && push >= HARD
		if (now != exotic) {
			exotic = now
			progress = 0f
		}
		if (!now && metal < TAKES) return
		val slot = if (now) EXOTIC else BEADS
		val makes = (if (now) AstronauticsBlocks.EXOTIC_MATTER else AstronauticsBlocks.DEGENERATE_MATTER).get()
		if (items.getStackInSlot(slot).count >= makes.defaultMaxStackSize) return
		progress += push * dt / (if (now) EXOTIC_SLOW else SynchrotronChamberBlockEntity.SLOW)
		if (progress < 1f) return
		progress = 0f
		if (now) beads -= PRESSES else metal -= TAKES
		items.setStackInSlot(slot, items.getStackInSlot(slot).let { if (it.isEmpty) ItemStack(makes) else it.copyWithCount(it.count + 1) })
	}

	// (Known as soon as it's loaded: on a ship just made, its first tick can be a while coming.)
	override fun onLoad() {
		super.onLoad()
		level?.let { Accelerator.loaded.load(it, worldPosition) }
	}

	override fun onChunkUnloaded() {
		super.onChunkUnloaded()
		level?.let { Accelerator.loaded.unload(it, worldPosition) }
	}

	override fun remove() {
		super.remove()
		level?.let { Accelerator.loaded.unload(it, worldPosition) }
	}

	override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.write(tag, registries, clientPacket)
		tag.putInt("Radius", radius)
		tag.putInt("Boosters", fitted)
		tag.putFloat("SentIn", sentIn)
		tag.putFloat("Beam", beam)
		tag.putFloat("Progress", progress)
		tag.putBoolean("Exotic", exotic)
		tag.putInt("Metal", metal)
		tag.putInt("Beads", beads)
		tag.put("Items", items.serializeNBT(registries))
		tag.put("Fed", ListTag().also { list ->
			for (feed in fed) list += CompoundTag().apply {
				putLong("Off", feed.off.asLong())
				putInt("Facing", feed.facing.get2DDataValue())
				putInt("Radius", feed.radius)
				putBoolean("Accelerator", feed.accelerator)
			}
		})
	}

	override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
		super.read(tag, registries, clientPacket)
		radius = tag.getInt("Radius")
		fitted = tag.getInt("Boosters")
		sentIn = tag.getFloat("SentIn")
		beam = tag.getFloat("Beam")
		progress = tag.getFloat("Progress")
		exotic = tag.getBoolean("Exotic")
		metal = tag.getInt("Metal")
		beads = tag.getInt("Beads")
		items.deserializeNBT(registries, tag.getCompound("Items"))
		fed = tag.getList("Fed", Tag.TAG_COMPOUND.toInt()).map { it as CompoundTag }.map { Accelerator.Feed(BlockPos.of(it.getLong("Off")), Direction.from2DDataValue(it.getInt("Facing")), it.getInt("Radius"), it.getBoolean("Accelerator")) }
	}

	override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
		fun line(key: String, vararg values: Any): MutableComponent = Component.translatable("astronautics.accelerator.$key", *values)
		fun add(text: MutableComponent, colour: ChatFormatting) = tooltip.add(Component.literal("     ").append(text.withStyle(colour)))
		tooltip.add(Component.literal("    ").append(line("title")))
		if (radius == 0) return add(line("not_laid"), ChatFormatting.GRAY)
		add(line("across", 2 * radius, boosters, Accelerator.PLACES - 1), ChatFormatting.GRAY)
		add(line("fed_by", fed.size, sentIn.toInt(), (radius / (Accelerator.GAIN * (1f + Accelerator.BOOST * boosters))).toInt() + 1), ChatFormatting.GRAY)
		add(line("beam", (beam * 100).toInt()), ChatFormatting.AQUA)
		if (push > 0f) add(line("a_bead", (SynchrotronChamberBlockEntity.SLOW / push).toInt()), ChatFormatting.GRAY)
		if (push >= HARD) add(line("an_exotic", (EXOTIC_SLOW / push).toInt()), ChatFormatting.LIGHT_PURPLE)
		else add(line("too_soft", 2 * HARD.roundToInt()), ChatFormatting.DARK_GRAY)
		add(line("taken", minOf(metal, TAKES), TAKES, minOf(beads, PRESSES), PRESSES), ChatFormatting.GRAY)
		add(line("made", items.getStackInSlot(BEADS).count, items.getStackInSlot(EXOTIC).count), ChatFormatting.GOLD)
		return true
	}

	companion object {
		/** What it's given: metal, and beads to press on; and what it makes: beads, and exotic matter. */
		const val METAL = 0
		const val PRESSED = 1
		const val BEADS = 2
		const val EXOTIC = 3

		/** How many ingots' worth a bead takes, two thirds of a synchrotron's; and how many beads exotic matter does. */
		const val TAKES = 24
		const val PRESSES = 4

		/** How hard a beam's to be for exotic matter: that of a ring 96 blocks across, all the way up. */
		const val HARD = 47.9f

		/** How long exotic matter takes, as [SynchrotronChamberBlockEntity.SLOW]. */
		const val EXOTIC_SLOW = 3840f

		/** How long its beam takes to come up (seconds). */
		private const val BUILDS = 30f
		private const val EVERY = 10
		private const val MISSES = 6
		private const val SENT = 40L
	}
}

/** What an accelerator passes through: unseen, drawn by its chamber. What's done to its frame's floor and posts is done to that. */
class AcceleratorRingBlock(properties: Properties) : Block(properties) {
	init {
		registerDefaultState(stateDefinition.any().setValue(PART, RING))
	}

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(PART)
	}

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE
	override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = when (state.getValue(PART)) {
		FLOOR -> LOW
		BEAM -> TOP
		else -> Shapes.block()
	}

	override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean = true
	override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos): Int = 0
	override fun getShadeBrightness(state: BlockState, level: BlockGetter, pos: BlockPos): Float = 1f

	private fun chamber(state: BlockState, level: Level, pos: BlockPos): AcceleratorChamberBlockEntity? = if (state.getValue(PART) == RING) null else Accelerator.of(level, pos)

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult =
		AcceleratorChamberBlock.put(chamber(state, level, pos), stack, level, player, hand)

	override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult = AcceleratorChamberBlock.taken(chamber(state, level, pos), level, player)

	override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
		if (!level.isClientSide && player.isCreative) Accelerator.of(level, pos)?.let { Accelerator.undo(level, it, pos, false) }
		return super.playerWillDestroy(level, pos, state, player)
	}

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) Accelerator.of(level, pos)?.let { Accelerator.undo(level, it, pos, true) }
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader, pos: BlockPos, player: Player): ItemStack =
		ItemStack(if (state.getValue(PART) == RING) Accelerator.piece else AstronauticsBlocks.ACCELERATOR_CHAMBER_ITEM.get() as Item)

	companion object {
		const val RING = 0
		const val FLOOR = 1
		const val POST = 2
		const val BEAM = 3

		/** Which part of it it's of: its ring, or its frame's floor, a post of that, or a beam over it. */
		val PART: IntegerProperty = IntegerProperty.create("part", RING, BEAM)

		internal val LOW: VoxelShape = box(0.0, 0.0, 0.0, 16.0, 8.0, 16.0)
		private val TOP: VoxelShape = box(0.0, 9.0, 0.0, 16.0, 16.0, 16.0)
	}
}
