package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock
import com.simibubi.create.content.redstone.link.LinkBehaviour
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.trip.Craft
import net.kernelpanicsoft.astronautics.content.flight.trip.Signal
import net.kernelpanicsoft.astronautics.content.flight.trip.Signals
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.RedstoneWallTorchBlock
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID

/** Craft for the trips' tests, as a player would build them: parts of Create's, Create: Offroad's and ours, steered by nothing but redstone links. */
object TestCraft {
	/** What each signal's link is set to. */
	private val FREQUENCIES: Map<Signal, Item> = Signal.entries.zip(listOf(Items.RED_DYE, Items.BLUE_DYE, Items.FEATHER, Items.IRON_INGOT, Items.COAL, Items.SLIME_BALL)).toMap()

	fun signals(craft: Craft, speed: Int = 0, height: Int = Signals.HEIGHT) = Signals(craft, Signal.entries.map { ItemStack(FREQUENCIES.getValue(it)) to ItemStack.EMPTY }, speed, height)

	private fun link(facing: Direction) = AllBlocks.REDSTONE_LINK.get().defaultBlockState().setValue(RedstoneLinkBlock.FACING, facing).setValue(RedstoneLinkBlock.RECEIVER, true)

	private fun tune(level: ServerLevel, pos: BlockPos, signal: Signal) {
		val link = level.getBlockEntity(pos) as SmartBlockEntity
		// (It's only a link once it's been read.)
		if (link.getBehaviour(LinkBehaviour.TYPE) == null) link.loadWithComponents(link.saveWithoutMetadata(level.registryAccess()), level.registryAccess())
		link.getBehaviour(LinkBehaviour.TYPE)!!.setFrequency(true, ItemStack(FREQUENCIES.getValue(signal)))
	}

	private fun assemble(level: ServerLevel, placed: Collection<BlockPos>): ServerSubLevel {
		val min = BlockPos(placed.minOf { it.x }, placed.minOf { it.y }, placed.minOf { it.z })
		val max = BlockPos(placed.maxOf { it.x }, placed.maxOf { it.y }, placed.maxOf { it.z })
		return SubLevelAssemblyHelper.assembleBlocks(level, placed.first(), placed, BoundingBox3i(min, max))
	}

	/** The computer aboard [ship], set to [signals]. */
	fun computer(level: ServerLevel, ship: UUID, signals: Signals? = null): FlightComputerBlockEntity =
		Flight.loaded(level).filter { PilotInput.shipAt(level, it) == ship }.firstNotNullOf { level.getBlockEntity(it) as? FlightComputerBlockEntity }.also { c -> signals?.let(c::signal) }

	private fun computer() = AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH).setValue(FlightComputerBlock.PROGRAM, 1)

	/**
	 * A car facing north, its lowest corner at [origin]: four wheels, each with a motor of its own behind a clutch, let in while FASTER's sent (its link puts out a torch that
	 * holds the clutch); links by its front wheels that turn them, and over all four to brake them.
	 */
	fun car(level: ServerLevel, origin: BlockPos, speed: Int = 128): ServerSubLevel {
		fun of(id: String) = ResourceLocation.fromNamespaceAndPath("offroad", id)
		val mount = BuiltInRegistries.BLOCK.get(of("wheel_mount"))
		check(mount !== Blocks.AIR) { "Create: Offroad isn't here" }
		val placed = LinkedHashMap<BlockPos, BlockState>()
		val links = HashMap<BlockPos, Signal>()
		fun at(x: Int, y: Int, z: Int) = origin.offset(x, y, z)
		for (x in 0..5) for (z in 0..5) if (x in 1..4 || z in 1..4) placed[at(x, 1, z)] = Blocks.SPRUCE_PLANKS.defaultBlockState()
		for (x in listOf(0, 5)) placed[at(x, 1, -1)] = Blocks.SPRUCE_PLANKS.defaultBlockState()
		for (x in 0..5) placed[at(x, 1, -1)] = Blocks.SPRUCE_PLANKS.defaultBlockState()
		for (z in listOf(0, 5)) {
			val inward = if (z == 0) 1 else -1
			for ((x, side) in listOf(0 to Direction.WEST, 5 to Direction.EAST)) {
				val dx = side.opposite.stepX
				placed[at(x, 0, z)] = mount.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, side)
				placed[at(x + dx, 0, z)] = AllBlocks.CLUTCH.get().defaultBlockState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X)
				placed[at(x + 2 * dx, 0, z)] = AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, side)
				// (The torch beside the clutch, on a block its link's on the far side of.)
				placed[at(x + 2 * dx, 0, z + inward)] = Blocks.STONE.defaultBlockState()
				placed[at(x + dx, 0, z + inward)] = Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, side)
				placed[at(x + 2 * dx, 0, z + 2 * inward)] = link(if (inward > 0) Direction.SOUTH else Direction.NORTH).also { links[at(x + 2 * dx, 0, z + 2 * inward)] = Signal.FASTER }
				placed[at(x, 1, z)] = link(if (inward > 0) Direction.NORTH else Direction.SOUTH).also { links[at(x, 1, z)] = Signal.BRAKE }
			}
		}
		// (Under the deck at either side of each front wheel: before the left one turns it right, before the right one left.)
		for ((pos, signal) in listOf(at(0, 0, -1) to Signal.RIGHT, at(0, 0, 1) to Signal.LEFT, at(5, 0, 1) to Signal.RIGHT, at(5, 0, -1) to Signal.LEFT)) { placed[pos] = link(Direction.DOWN); links[pos] = signal }
		placed[at(2, 2, 4)] = computer()
		for ((pos, state) in placed.entries.sortedBy { (_, state) -> if (state.isCollisionShapeFullBlock(level, origin)) 0 else 1 }) level.setBlock(pos, state, Block.UPDATE_ALL)
		for ((pos, signal) in links) tune(level, pos, signal)
		for (z in listOf(0, 5)) for ((x, side) in listOf(0 to Direction.WEST, 5 to Direction.EAST)) {
			val motor = at(x + 2 * side.opposite.stepX, 0, z)
			(level.getBlockEntity(motor) as SmartBlockEntity).getBehaviour(ScrollValueBehaviour.TYPE)!!.setValue(if (side == Direction.WEST) speed else -speed)
			level.getBlockEntity(at(x, 0, z))!!.let { wheel ->
				val tag = wheel.saveWithoutMetadata(level.registryAccess())
				tag.put("CurrentStack", ItemStack(BuiltInRegistries.ITEM.get(of("large_tire"))).saveOptional(level.registryAccess()) as CompoundTag)
				wheel.loadWithComponents(tag, level.registryAccess())
			}
		}
		return assemble(level, placed.keys)
	}

	/** A plane's body facing north, its links in a row by its computer, each at [signal][reads] ([TripsGameTest] gives it its air). */
	fun plane(level: ServerLevel, origin: BlockPos): ServerSubLevel {
		val placed = LinkedHashMap<BlockPos, BlockState>()
		fun at(x: Int, y: Int, z: Int) = origin.offset(x, y, z)
		for (z in 0..8) placed[at(0, 0, z)] = Blocks.SPRUCE_PLANKS.defaultBlockState()
		for (x in -5..5) for (z in 2..3) placed[at(x, 0, z)] = Blocks.SPRUCE_PLANKS.defaultBlockState()
		for (x in -2..2) placed[at(x, 0, 8)] = Blocks.SPRUCE_PLANKS.defaultBlockState()
		placed[at(0, 1, 4)] = computer()
		val links = Signal.entries.associateBy { at(it.ordinal - 5 + if (it.ordinal > 2) 5 else 0, 1, 2) }
		for (pos in links.keys) placed[pos] = link(Direction.UP)
		for ((pos, state) in placed) level.setBlock(pos, state, Block.UPDATE_ALL)
		for ((pos, signal) in links) tune(level, pos, signal)
		return assemble(level, placed.keys)
	}

	/** What the links aboard [ship] get of each signal (0..1), read off the blocks themselves. */
	fun received(level: ServerLevel, ship: ServerSubLevel): Map<Signal, Double> {
		val all = HashMap<Signal, Double>()
		val box = ship.plot.boundingBox
		for (pos in BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			val state = level.getBlockState(pos)
			if (state.block !is RedstoneLinkBlock) continue
			val stack = (level.getBlockEntity(pos) as SmartBlockEntity).getBehaviour(LinkBehaviour.TYPE)!!.networkKey.first.stack
			val signal = FREQUENCIES.entries.firstOrNull { stack.`is`(it.value) }?.key ?: continue
			all[signal] = state.getSignal(level, pos, Direction.UP) / 15.0
		}
		return all
	}
}
