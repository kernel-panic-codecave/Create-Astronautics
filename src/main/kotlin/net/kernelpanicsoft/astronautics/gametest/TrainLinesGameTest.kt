package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.Create
import com.simibubi.create.content.trains.entity.Train
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import kotlin.math.abs
import kotlin.math.hypot

/** Train lines (TrainLines): a real train of Create's round three stations, its line named, where it runs, and how well it's known when it comes. */
class TrainLinesGameTest {
	private fun long(leg: List<TrainLines.Run>) = leg.sumOf { run -> (1 until run.x.size).sumOf { k -> hypot((run.x[k] - run.x[k - 1]).toDouble(), (run.z[k] - run.z[k - 1]).toDouble()) } }

	@GameTest(template = MEDIUM, batch = "astronautics_train_lines", timeoutTicks = 5000)
	fun GameTestHelper.runsALine() {
		val level = level as ServerLevel
		val server = level.server
		val corner = absolutePos(BlockPos(0, 0, 0)).let { BlockPos(it.x + 1200, 120, it.z) }
		fun forced(on: Boolean) { for (i in -2..12) for (j in -2..12) level.setChunkForced((corner.x shr 4) + i, (corner.z shr 4) + j, on) }
		forced(true)
		val test = TestTrain(level, corner.x, corner.y, corner.z, 120, 120)
		test.lay()
		var harbour = BlockPos.ZERO; var mill = BlockPos.ZERO; var summit = BlockPos.ZERO
		var train: Train? = null
		var tick = 0
		var was: String? = null
		var stops = 0
		// (When each stop's been said to be reached, by when it was said.)
		val said = ArrayList<Triple<String, Int, Int>>()
		var worst = 0
		onEachTick {
			tick++
			when (tick) {
				20 -> {
					harbour = test.station(test.south(20), Direction.WEST, Direction.SOUTH)
					mill = test.station(test.south(80), Direction.WEST, Direction.NORTH)
					summit = test.station(test.east(100), Direction.SOUTH, Direction.WEST)
				}
				40 -> { test.named(harbour, "Harbour"); test.named(mill, "Mill"); test.named(summit, "Summit"); test.built(harbour) }
				50 -> train = test.train(harbour)
				60 -> {
					val at = test.at(harbour)
					assertTrue(TrainLines.calls(server, train!!.graph, at.station!!).isEmpty(), "it has a line with no schedule")
					test.sent(train!!, listOf("Mill", "Summit", "Harbour"), 5)
					val calls = TrainLines.calls(server, train!!.graph, at.station!!)
					assertTrue(calls.map { it.stops } == listOf(listOf("Harbour", "Mill", "Summit")) && calls[0].name == "", "what calls there's told as $calls")
					TrainLines.name(server, train!!.graph, at.station!!, calls[0].stops, " Coast Line ", 0x3366FF)
					val line = TrainLines.lines.single()
					val legs = line.runs.map(::long)
					CreateAstronautics.LOGGER.info("Lines: {}, legs of {} blocks in {} corners", line.stops, legs, line.runs.map { leg -> leg.map { it.x.size } })
					assertTrue(line.name == "Coast Line" && line.colour == 0x3366FF, "it's named ${line.name}")
					for ((stop, track) in line.stops.zip(listOf(test.south(20), test.south(80), test.east(100)))) assertTrue(hypot(stop.x - track.x - 0.5, stop.z - track.z - 0.5) < 1.0, "$stop isn't at $track")
					// (To the harbour from the summit, to the mill, and on to the summit.)
					assertTrue(abs(legs[1] - 60) < 1.0 && abs(legs[0] - legs[1] - legs[2]) < 1.0 && legs[2] in 160.0..185.0, "its legs are $legs")
				}
			}
			if (tick <= 60) return@onEachTick
			val it = train!!
			assertTrue(!it.derailed, "it's come off its track")
			val now = it.getCurrentStation()?.name
			if (now != null && now != was) {
				stops++
				val off = said.filter { (to, _, _) -> to == now }.map { (_, at, due) -> at to due - tick }
				CreateAstronautics.LOGGER.info("Lines: tick {}, stop {} at {}: said to be {}", tick, stops, now, off)
				// (Once it's been all the way round.)
				if (stops > 5) worst = maxOf(worst, off.maxOfOrNull { (_, by) -> abs(by) } ?: 0)
				said.clear()
			}
			was = now
			if (tick % 40 == 0) {
				val times = TrainLines.times(server).single()
				val due = times.trains.single()
				if (due.ticks > 0) said += Triple(TrainLines.lines.single().stops[due.next].name, tick, tick + due.ticks)
				if (tick % 400 == 0) CreateAstronautics.LOGGER.info("Lines: tick {}, {}, at {}", tick, times, it.carriages[0].leadingPoint.getPosition(it.graph))
			}
			if (tick % 100 == 0 && stops < 2) CreateAstronautics.LOGGER.info("Lines: tick {}, drivers {}, entity {}, {}, to {}, {} {}, speed {}", tick, it.carriages.map { c -> c.presentConductors }, it.carriages[0].anyAvailableEntity(), it.runtime.state, it.navigation.destination?.name,
				it.status.navigation, it.status.conductor, it.speed)
			assertTrue(tick < 1000 || stops > 1, "it's not set off")
			if (stops < 9 && tick < 4800) return@onEachTick
			// (Given another round, its line goes with it; and it's none once it's no name.)
			test.sent(it, listOf("Harbour", "Summit"), 5)
			TrainLines.name(server, it.graph, test.at(harbour).station!!, listOf("Harbour", "Mill", "Summit"), "Coast Line", 0x3366FF)
			val after = TrainLines.lines.single()
			val calls = TrainLines.calls(server, it.graph, test.at(mill).station!!)
			TrainLines.name(server, it.graph, test.at(harbour).station!!, listOf("Harbour", "Summit"), "", 0)
			val none = TrainLines.lines
			CreateAstronautics.LOGGER.info("Lines: done after {} ticks and {} stops, {} ticks out at most; then {}, {} left", tick, stops, worst, after.stops.map { it.name }, none.size)
			Create.RAILWAYS.removeTrain(it.id)
			forced(false)
			assertTrue(stops >= 9, "it's made $stops stops in $tick ticks")
			assertTrue(worst < 120, "its times were $worst ticks out")
			assertTrue(after.stops.map { it.name } == listOf("Harbour", "Summit") && calls.isEmpty() && none.isEmpty(), "given another round it's ${after.stops}, $calls calls at the mill, and then there are $none")
			succeed()
		}
	}
}
