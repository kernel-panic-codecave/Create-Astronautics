package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.flight.trip.Craft
import net.kernelpanicsoft.astronautics.content.flight.trip.Signal
import net.kernelpanicsoft.astronautics.content.flight.trip.Signals
import net.kernelpanicsoft.astronautics.content.flight.trip.Trips
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/** Short trips by land and air (Trips): a car of real parts driven by its links along a way, over steps and round bends; a plane by its links; and a ship on its own engines and antigravity. */
class TripsGameTest {
	private fun forced(level: ServerLevel, from: BlockPos, wide: Int, on: Boolean) { for (x in -1..wide / 16 + 1) for (z in -1..wide / 16 + 1) level.setChunkForced((from.x shr 4) + x, (from.z shr 4) + z, on) }

	/** The chunks round ([x], [z]) held a while by a ticket of the tests' own: what keeps a ship under way loaded lets go of the forced ones as it gets there (Unmanned). */
	private fun held(level: ServerLevel, x: Double, z: Double) { val at = ChunkPos(floor(x).toInt() shr 4, floor(z).toInt() shr 4); level.chunkSource.addRegionTicket(HELD, at, 5, at) }
	private fun gone(level: ServerLevel, ship: ServerSubLevel) { if (!ship.isRemoved) SubLevelContainer.getContainer(level)?.removeSubLevel(ship, SubLevelRemovalReason.REMOVED) }
	private fun asked(name: String) = System.getProperty("astronautics.flightOnly")?.split(',')?.contains(name) != false

	/** 120 blocks with a step up a block and one down, and two bends, to its end; its clutches and wheels worked by nothing but its computer's signals. */
	@GameTest(template = MEDIUM, batch = "astronautics_trip_car", timeoutTicks = 3000)
	fun GameTestHelper.drivesAlongAWay() {
		if (!asked("drivesAlongAWay")) return succeed()
		val level = level as ServerLevel
		val wide = 112
		val corner = absolutePos(BlockPos(0, 0, 0)).let { BlockPos(it.x + 400, 120, it.z) }
		forced(level, corner, wide, true)
		for (x in 0 until wide) for (z in 0 until wide) { level.getChunk(corner.x + x shr 4, corner.z + z shr 4); for (y in 0..(if (z in 40..60) 1 else 0)) level.setBlock(corner.offset(x, y, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS) }
		val ship = TestCraft.car(level, corner.offset(20, 3, 95))
		fun place() = JOMLConversion.toMojang(ship.logicalPose().position())
		val x = doubleArrayOf(23.0, 23.0, 60.0, 90.0).map { it + corner.x }.toDoubleArray(); val z = doubleArrayOf(95.0, 30.0, 15.0, 70.0).map { it + corner.z }.toDoubleArray()
		var tick = 0
		var off = 0.0
		var fastest = 0.0
		onEachTick {
			tick++
			if (tick == 60) {
				// (Left to itself, it's not to have gone anywhere.)
				val at = place()
				assertTrue(hypot(at.x - x[0], at.z - z[0]) < 4.0, "it's gone off by itself to ${at.subtract(corner.x + 0.0, corner.y + 0.0, corner.z + 0.0)}")
				val computer = TestCraft.computer(level, ship.uniqueId, TestCraft.signals(Craft.CAR))
				Trips.send(level, computer.blockPos, "the end", x, z)?.let { fail(it.string) }
			}
			if (tick <= 60) return@onEachTick
			val computer = TestCraft.computer(level, ship.uniqueId)
			val at = place()
			if (tick % 20 == 0) held(level, at.x, at.z)
			val speed = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d()).length()
			fastest = max(fastest, speed)
			off = max(off, (0 until x.size - 1).minOf { k ->
				val ux = x[k + 1] - x[k]; val uz = z[k + 1] - z[k]
				val t = (((at.x - x[k]) * ux + (at.z - z[k]) * uz) / (ux * ux + uz * uz)).coerceIn(0.0, 1.0)
				hypot(x[k] + ux * t - at.x, z[k] + uz * t - at.z)
			})
			if (tick % 40 == 0) CreateAstronautics.LOGGER.info("Car: tick {}, at {}, {} blocks a second, {}", tick, at.subtract(corner.x + 0.0, corner.y + 0.0, corner.z + 0.0), speed, TestCraft.received(level, ship))
			if (computer.trip != null && tick < 2900) return@onEachTick
			val end = hypot(at.x - x.last(), at.z - z.last())
			CreateAstronautics.LOGGER.info("Car: done after {} ticks, {} blocks from its end, never more than {} off its way, {} blocks a second at most", tick, end, off, fastest)
			gone(level, ship)
			forced(level, corner, wide, false)
			assertTrue(computer.trip == null && end < 9.0 && off < 6.0, "after $tick ticks it's $end blocks from its end, and was $off off its way")
			succeed()
		}
	}

	/** Over a ridge to a place 600 blocks on, and round over it: a plane whose air is the test's (thrust, lift by how its wings meet it, and a rudder's and an elevator's turn), by what its links really get. */
	@GameTest(template = MEDIUM, batch = "astronautics_trip_plane", timeoutTicks = 4000)
	fun GameTestHelper.fliesOverARidge() {
		if (!asked("fliesOverARidge")) return succeed()
		val level = level as ServerLevel
		val corner = absolutePos(BlockPos(0, 0, 0)).let { BlockPos(it.x + 800, 120, it.z) }
		val seen = HashSet<Long>()
		fun load(x: Double, z: Double) { for (i in -1..1) for (j in -1..1) { val cx = (x.toInt() shr 4) + i; val cz = (z.toInt() shr 4) + j; if (seen.add((cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL))) level.setChunkForced(cx, cz, true) } }
		for (dz in 0..700 step 16) load(corner.x + 0.0, corner.z - dz + 0.0)
		for (x in -40..160) for (z in 300..316) { level.getChunk(corner.x + x shr 4, corner.z - z shr 4); level.setBlock(corner.offset(x, 20, -z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS) }
		val ship = TestCraft.plane(level, corner)
		val toX = corner.x + 120.0; val toZ = corner.z - 600.0
		var tick = 0
		var over = Double.POSITIVE_INFINITY
		var lowest = Double.POSITIVE_INFINITY
		var round = 0
		onEachTick {
			tick++
			if (ship.isRemoved) fail("its plane's gone, at tick $tick")
			val handle = RigidBodyHandle.of(ship)!!
			val pose = ship.logicalPose()
			val at = pose.position()
			load(at.x(), at.z())
			if (tick % 20 == 0) held(level, at.x(), at.z())
			if (tick == 3) {
				val computer = TestCraft.computer(level, ship.uniqueId, TestCraft.signals(Craft.PLANE, height = 50))
				Trips.send(level, computer.blockPos, "the far side", doubleArrayOf(toX), doubleArrayOf(toZ))?.let { fail(it.string) }
				handle.addLinearAndAngularVelocity(Vector3d(0.0, 0.0, -12.0), Vector3d())
			}
			if (tick < 3) return@onEachTick
			val got = TestCraft.received(level, ship)
			fun of(signal: Signal) = got[signal] ?: 0.0
			val mass = ship.massTracker.mass
			val v = handle.getLinearVelocity(Vector3d()); val spin = handle.getAngularVelocity(Vector3d())
			val front = pose.transformNormal(Vector3d(0.0, 0.0, -1.0)); val up = pose.transformNormal(Vector3d(0.0, 1.0, 0.0)); val right = pose.transformNormal(Vector3d(1.0, 0.0, 0.0))
			val along = v.dot(front); val sink = -v.dot(up); val slip = v.dot(right)
			// (Blocks a second a second: weight's carried at 18 a second with its nose 5 degrees up.)
			val a = Vector3d(front).mul(14.0 * of(Signal.FASTER) - 0.02 * along * abs(along)).fma((0.18 * along * sink).coerceIn(-25.0, 25.0), up).fma(-0.12 * max(along, 0.0) * slip, right)
			handle.applyLinearImpulse(pose.transformNormalInverse(a).mul(mass / 20.0))
			val grip = (along / 15.0).coerceIn(0.0, 1.5)
			val turn = Vector3d(right).mul((of(Signal.UP) - of(Signal.DOWN)) * 1.0 * grip).fma(-(of(Signal.RIGHT) - of(Signal.LEFT)) * 0.9 * grip, up)
			// (Rolled level by its wings' lean.)
			turn.add(Vector3d(up).cross(0.0, 1.0, 0.0).mul(1.5))
			handle.addLinearAndAngularVelocity(Vector3d(), turn.sub(Vector3d(spin).mul(1.5)).div(20.0))
			if (tick % 100 == 0) CreateAstronautics.LOGGER.info("Plane: tick {}, {} {} {} from its start, {} blocks a second, {}", tick, (at.x() - corner.x).toInt(), (at.y() - corner.y).toInt(), (corner.z - at.z()).toInt(), v.length(), got)
			if (corner.z - at.z() in 295.0..321.0) over = minOf(over, at.y() - corner.y - 21.0)
			if (tick > 200) lowest = minOf(lowest, at.y())
			val trip = TestCraft.computer(level, ship.uniqueId).trip ?: return@onEachTick fail("it's given up at tick $tick, at $at")
			if (trip.there) round++
			if (round < 800 && tick < 3900) return@onEachTick
			val far = hypot(at.x() - toX, at.z() - toZ)
			CreateAstronautics.LOGGER.info("Plane: after {} ticks {} blocks from over its end, {} over the ridge, never under {}", tick, far, over, lowest)
			gone(level, ship)
			for (key in seen) level.setChunkForced((key shr 32).toInt(), key.toInt(), false)
			assertTrue(round >= 800 && far < 180.0 && over > 15.0, "after $tick ticks it's $far blocks from over its end, $round ticks round it, and was $over over the ridge")
			succeed()
		}
	}

	/** A ship with an engine, a gyroscope and an antigravity drive of its own: nothing wired; 300 blocks on and hung over its end. */
	@GameTest(template = MEDIUM, batch = "astronautics_trip_own", timeoutTicks = 3000)
	fun GameTestHelper.hoversThere() {
		if (!asked("hoversThere")) return succeed()
		val level = level as ServerLevel
		val corner = absolutePos(BlockPos(0, 0, 0)).let { BlockPos(it.x + 1200, 120, it.z) }
		for (dz in -64..340 step 16) for (dx in -48..96 step 16) level.setChunkForced(corner.x + dx shr 4, corner.z - dz shr 4, true)
		for (x in -4..6) for (z in -4..6) level.setBlock(corner.offset(x, 0, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS)
		val ship = FlightGameTest().hoverer(level, corner.offset(0, 2, 0))
		val toX = corner.x + 40.0; val toZ = corner.z - 260.0
		var tick = 0
		var hung = 0
		onEachTick {
			tick++
			if (ship.isRemoved) fail("its ship's gone, at tick $tick")
			if (tick == 40) {
				val mine = TestCraft.computer(level, ship.uniqueId, Signals(Craft.PLANE))
				Trips.send(level, mine.blockPos, "over there", doubleArrayOf(toX), doubleArrayOf(toZ))?.let { fail(it.string) }
			}
			if (tick <= 40) return@onEachTick
			val at = ship.logicalPose().position()
			if (tick % 20 == 0) held(level, at.x(), at.z())
			val v = RigidBodyHandle.of(ship)!!.getLinearVelocity(Vector3d())
			if (tick % 100 == 0) CreateAstronautics.LOGGER.info("Hovering: tick {}, {} {} {} from its start, {} blocks a second", tick, (at.x() - corner.x).toInt(), (at.y() - corner.y).toInt(), (corner.z - at.z()).toInt(), v.length())
			val trip = TestCraft.computer(level, ship.uniqueId).trip ?: return@onEachTick fail("it's given up at tick $tick, at $at")
			val far = hypot(at.x() - toX, at.z() - toZ)
			hung = if (trip.there && far < 15.0 && v.length() < 2.0) hung + 1 else 0
			if (hung < 200 && tick < 2900) return@onEachTick
			CreateAstronautics.LOGGER.info("Hovering: after {} ticks {} blocks from over its end, going {}", tick, far, v.length())
			gone(level, ship)
			for (dz in -64..340 step 16) for (dx in -48..96 step 16) level.setChunkForced(corner.x + dx shr 4, corner.z - dz shr 4, false)
			assertTrue(hung >= 200, "after $tick ticks it's $far blocks from over its end, going ${v.length()}")
			succeed()
		}
	}

	private companion object { val HELD: TicketType<ChunkPos> = TicketType.create("astronautics_trips_test", compareBy(ChunkPos::toLong), 200) }
}
