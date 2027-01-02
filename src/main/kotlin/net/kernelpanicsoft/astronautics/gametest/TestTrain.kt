package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.Create
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock
import com.simibubi.create.content.trains.entity.Train
import com.simibubi.create.content.trains.schedule.Schedule
import com.simibubi.create.content.trains.schedule.ScheduleEntry
import com.simibubi.create.content.trains.schedule.condition.ScheduleWaitCondition
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction
import com.simibubi.create.content.trains.station.StationBlockEntity
import com.simibubi.create.content.trains.track.TrackBlock
import com.simibubi.create.content.trains.track.TrackBlockEntity
import com.simibubi.create.content.trains.track.TrackShape
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.item.DyeColor
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import java.util.UUID

/** Create's own track, stations and a train for tests: [down] blocks south from ([x], [z]), round a bend to the east, and [over] on from there, [y] the track's own height. */
class TestTrain(private val level: ServerLevel, private val x: Int, private val y: Int, private val z: Int, private val down: Int, private val over: Int) {
	/** The track [far] blocks along its first straight, and along its second. */
	fun south(far: Int) = BlockPos(x, y, z + far)
	fun east(far: Int) = BlockPos(x + BEND + 1 + far, y, z + down + BEND)

	/** The ground made level under it, and the track laid as a player lays it. */
	fun lay() {
		for (k in -2..down) for (side in -3..3) bed(x + side, z + k)
		for (dx in -3..BEND + 3) for (dz in 0..BEND + 3) bed(x + dx, z + down + dz)
		for (k in 0..over + 2) for (side in -3..3) bed(x + BEND + 1 + k, z + down + BEND + side)
		val track = AllBlocks.TRACK.get().defaultBlockState()
		for (k in 0..down) level.setBlock(south(k), track.setValue(TrackBlock.SHAPE, TrackShape.ZO), Block.UPDATE_ALL)
		val start = south(down)
		used(AllBlocks.TRACK.asStack(64), listOf(start to 0f, BlockPos(x + BEND, y - 1, z + down + BEND) to -90f))
		// (As tight as it goes, with straight track before and after it.)
		check((0..BEND).any { (level.getBlockEntity(start.south(it)) as? TrackBlockEntity)?.connections?.isNotEmpty() == true }) { "no curve laid" }
		for (k in 0..over) level.setBlock(east(k), track.setValue(TrackBlock.SHAPE, TrackShape.XO), Block.UPDATE_ALL)
	}

	private fun bed(x: Int, z: Int) {
		level.getChunk(x shr 4, z shr 4)
		for (up in 0..14) { val at = BlockPos(x, y + up, z); if (!level.getBlockState(at).isAir) level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS) }
		level.setBlock(BlockPos(x, y - 1, z), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS)
		for (under in 2..14) { val at = BlockPos(x, y - under, z); if (under > 2 && level.getBlockState(at).isSolid) break; level.setBlock(at, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS) }
	}

	/** What's in hand used on top of each of these in turn, looked along. */
	private fun used(stack: ItemStack, on: List<Pair<BlockPos, Float>>) {
		val player = FakePlayerFactory.getMinecraft(level)
		player.setItemInHand(InteractionHand.MAIN_HAND, stack)
		for ((pos, yaw) in on) {
			player.moveTo(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5, yaw, 30f)
			stack.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(pos).add(0.0, 0.5, 0.0), Direction.UP, pos, false)))
		}
	}

	/** (Placed by someone looking the way trains come into it.) A station at [track], three blocks to the side of it that's [side]; trains at it stand out [back] from there. It's where it's returned. */
	fun station(track: BlockPos, side: Direction, back: Direction): BlockPos {
		val at = track.relative(side, 3)
		used(AllBlocks.TRACK_STATION.asStack(), listOf(track to back.opposite.toYRot(), at.below() to back.opposite.toYRot()))
		check(level.getBlockEntity(at) is StationBlockEntity) { "no station laid at $at" }
		return at
	}

	fun at(station: BlockPos) = level.getBlockEntity(station) as StationBlockEntity
	fun named(station: BlockPos, name: String) = check(at(station).updateName(name)) { "the station at $station isn't on the track" }

	/** A carriage of a train at [station], with a blaze at either end to drive it, and two seats. */
	fun built(station: BlockPos) {
		val way = at(station).assemblyDirection
		val side = way.clockWise
		val front = at(station).edgePoint.globalPosition.relative(way).above()
		fun put(along: Int, across: Int, up: Int, state: BlockState) = level.setBlock(front.relative(way, along).relative(side, across).above(up), state, Block.UPDATE_ALL)
		val casing = AllBlocks.RAILWAY_CASING.defaultState
		for (k in -1..7) for (s in -1..1) { put(k, s, 1, casing); put(k, s, 5, casing) }
		for (k in -1..7) for (s in listOf(-1, 1)) { put(k, s, 2, Blocks.SPRUCE_PLANKS.defaultBlockState()); for (up in 3..4) put(k, s, up, if (k == -1 || k == 7) Blocks.SPRUCE_PLANKS.defaultBlockState() else Blocks.GLASS.defaultBlockState()) }
		val blaze = AllBlocks.BLAZE_BURNER.defaultState.setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING)
		for ((controls, driver, facing) in listOf(Triple(-1, 0, way), Triple(7, 6, way.opposite))) {
			put(controls, 0, 2, AllBlocks.TRAIN_CONTROLS.defaultState.setValue(BlockStateProperties.HORIZONTAL_FACING, facing))
			put(driver, 0, 2, blaze)
		}
		for (k in listOf(2, 4)) put(k, 0, 2, AllBlocks.SEATS.get(DyeColor.RED).defaultState)
		val track = AllBlocks.TRACK.get()
		for (k in listOf(0, 6)) front.relative(way, k).below().let { put(k, 0, 0, track.getBogeyAnchor(level, it, level.getBlockState(it))) }
		level.addFreshEntity(SuperGlueEntity(level, SuperGlueEntity.span(front.relative(way, -1).relative(side, -1), front.relative(way, 7).relative(side, 1).above(5))))
	}

	fun train(station: BlockPos): Train {
		val at = at(station)
		check(at.enterAssemblyMode(null)) { "the station can't assemble" }
		at.assemble(UUID.randomUUID())
		at.exitAssemblyMode()
		return at.station?.presentTrain ?: Create.RAILWAYS.trains.values.lastOrNull { it.currentStation == at.station?.id } ?: error("no train: ${at.persistentData}")
	}

	/** [train] sent round [stops] for ever, [seconds] at each. */
	fun sent(train: Train, stops: List<String>, seconds: Int) {
		val schedule = Schedule(stops.map { stop ->
			val to = DestinationInstruction().also { it.data.putString("Text", stop) }
			val stay = ScheduledDelay().also { it.data.putInt("Value", seconds) }
			ScheduleEntry(to, mutableListOf(mutableListOf<ScheduleWaitCondition>(stay)))
		}.toMutableList(), true, 0)
		train.runtime.setSchedule(schedule, true)
	}

	private companion object { const val BEND = 16 }
}
