package net.kernelpanicsoft.astronautics.content.flight.plan

import com.mojang.serialization.MapCodec
import com.simibubi.create.AllItems
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.ShipParts
import net.kernelpanicsoft.astronautics.content.flight.trip.LinkHands
import net.kernelpanicsoft.astronautics.content.flight.trip.Signals
import net.kernelpanicsoft.astronautics.content.flight.trip.Trip
import net.kernelpanicsoft.astronautics.content.flight.trip.Trips
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import org.joml.Vector3d
import kotlin.math.abs

/**
 * How the plan's next burn is to be flown, as its computer has it: which way to burn ([way], the level's axes), how much is
 * left of it ([left], blocks a second), how long that takes ([lasts], seconds at full throttle; infinite with no engines),
 * when it starts ([from], play time), and whether it's begun ([burning]).
 */
class BurnGuide(val way: Vector3d, val left: Double, val lasts: Double, val from: Double, val burning: Boolean) {
	/** Whether it's near enough to [other] that nobody need be told. */
	fun near(other: BurnGuide): Boolean = burning == other.burning && way.dot(other.way) > 0.99998 && abs(left - other.left) <= 0.01 * other.left &&
		(from == other.from || abs(from - other.from) < 0.25)
}

/** A flight computer: the ship's plan as it knows it ([FlightComputers.agree]), and how its next burn's to be flown ([guide]). */
class FlightComputerBlockEntity(pos: BlockPos, state: BlockState) : FlightPartBlockEntity(AstronauticsBlocks.FLIGHT_COMPUTER_ENTITY.get(), pos, state) {
	var plan = FlightPlan()
		private set
	var guide: BurnGuide? = null
		private set

	/** How its craft's driven or flown over short trips, and the one it's on, if it is ([Trips]). */
	var signals = Signals()
		private set
	var trip: Trip? = null
		private set
	val hands = LinkHands(this)

	fun signal(signals: Signals) {
		hands.release()
		this.signals = signals
		setChanged()
		tell()
	}

	fun go(trip: Trip?) {
		this.trip = trip
		setChanged()
		tell()
	}

	override fun setRemoved() {
		super.setRemoved()
		hands.release()
	}

	/** How many of its programs are in it ([Voyages]' numbers), and whether it can fly the plan itself. */
	val programs: Int get() = blockState.getValue(FlightComputerBlock.PROGRAM)
	val flies: Boolean get() = programs >= Voyages.BURNS

	override fun addTo(parts: ShipParts) {
		parts.computers += this
	}

	fun adopt(plan: FlightPlan) {
		this.plan = plan
		setChanged()
		tell()
	}

	/** How the next burn's to be flown now (server); clients told when it's changed enough to see. */
	fun show(guide: BurnGuide?) {
		val was = this.guide
		if (was == null && guide == null || was != null && guide != null && guide.near(was)) return
		this.guide = guide
		tell()
	}

	private fun tell() {
		level?.takeIf { !it.isClientSide }?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
	}

	override fun writeSynced(tag: CompoundTag) {
		super.writeSynced(tag)
		tag.put("plan", plan.save())
		level?.let { tag.put("signals", signals.save(it.registryAccess())) }
		tag.put("trip", trip?.save() ?: CompoundTag())
		tag.put("guide", CompoundTag().also { to ->
			guide?.let {
				to.putDouble("x", it.way.x); to.putDouble("y", it.way.y); to.putDouble("z", it.way.z)
				to.putDouble("left", it.left); to.putDouble("lasts", it.lasts); to.putDouble("from", it.from); to.putBoolean("burning", it.burning)
			}
		})
	}

	override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.saveAdditional(tag, registries)
		tag.put("plan", plan.save())
		tag.put("signals", signals.save(registries))
		tag.put("trip", trip?.save() ?: CompoundTag())
	}

	override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
		super.loadAdditional(tag, registries)
		if (tag.contains("plan")) plan = FlightPlan.load(tag.getCompound("plan")).let { if (it.same(plan)) plan else it }
		if (tag.contains("signals")) signals = Signals.load(tag.getCompound("signals"), registries)
		if (tag.contains("trip")) trip = Trip.load(tag.getCompound("trip"))
		if (tag.contains("guide")) guide = tag.getCompound("guide").takeIf { it.contains("left") }?.let {
			BurnGuide(Vector3d(it.getDouble("x"), it.getDouble("y"), it.getDouble("z")), it.getDouble("left"), it.getDouble("lasts"), it.getDouble("from"), it.getBoolean("burning"))
		}
	}
}

/**
 * A flight computer (docs/space.md: flight plans): used, it opens the map on its ship's orbit, where burns are planned; aboard, it marks
 * the next one on the navball. Programs put in it (used on it, one after another; a wrench takes the last out) let it do more: fly them itself,
 * go to orbits, go to other bodies, take off and land ([PROGRAM]: how many). Used sneaking, it's told how its craft is driven or flown by land and air (Trips).
 */
class FlightComputerBlock(properties: BlockBehaviour.Properties) : HorizontalDirectionalBlock(properties), EntityBlock {
	init {
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PROGRAM, 0))
	}

	override fun codec(): MapCodec<FlightComputerBlock> = CODEC

	override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
		builder.add(FACING, PROGRAM)
	}

	// (Its screen toward whoever places it.)
	override fun getStateForPlacement(context: BlockPlaceContext): BlockState = defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = FlightComputerBlockEntity(pos, state)

	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL

	override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
		if (!state.`is`(newState.block) && !level.isClientSide && !movedByPiston) for (n in 1..state.getValue(PROGRAM)) popResource(level, pos, ItemStack(program(n)))
		super.onRemove(state, level, pos, newState, movedByPiston)
	}

	override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
		val has = state.getValue(PROGRAM)
		val n = (1..MOST).firstOrNull { stack.`is`(program(it)) }
		val put = n != null
		if (put && n!! <= has || !put && !(has > 0 && AllItems.WRENCH.isIn(stack))) return super.useItemOn(stack, state, level, pos, player, hand, hit)
		if (put && n!! > has + 1) {
			if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.astronautics.computer.needs", program(has + 1).description), true)
			return ItemInteractionResult.sidedSuccess(level.isClientSide)
		}
		if (!level.isClientSide) {
			level.setBlock(pos, state.setValue(PROGRAM, if (put) n!! else has - 1), Block.UPDATE_ALL)
			if (put) stack.consume(1, player) else player.inventory.placeItemBackInInventory(ItemStack(program(has)))
			level.playSound(null, pos, if (put) SoundEvents.METAL_PLACE else SoundEvents.METAL_BREAK, SoundSource.BLOCKS, 0.7f, 1.3f)
			player.displayClientMessage(Component.translatable("message.astronautics.computer.program.${if (put) n else has - 1}"), true)
		}
		return ItemInteractionResult.sidedSuccess(level.isClientSide)
	}

	override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
		if (level.isClientSide) (if (player.isSecondaryUseActive) onSignals else onOpen)(pos)
		return InteractionResult.sidedSuccess(level.isClientSide)
	}

	companion object {
		val CODEC: MapCodec<FlightComputerBlock> = simpleCodec(::FlightComputerBlock)
		/** How many programs one takes, and how many are in it. */
		const val MOST = 4
		val PROGRAM: IntegerProperty = IntegerProperty.create("program", 0, MOST)

		/** The [n]th of its programs. */
		fun program(n: Int): Item = when (n) { 1 -> AstronauticsBlocks.FLIGHT_PROGRAM; 2 -> AstronauticsBlocks.ORBIT_PROGRAM; 3 -> AstronauticsBlocks.TRANSFER_PROGRAM; else -> AstronauticsBlocks.ARRIVAL_PROGRAM }.get()

		/** On the client: one's used (MapClient: the map opened on its ship). */
		@JvmField
		var onOpen: (BlockPos) -> Unit = {}

		/** On the client: one's used sneaking (its signals' screen). */
		@JvmField
		var onSignals: (BlockPos) -> Unit = {}
	}
}
