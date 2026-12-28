package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.space.GiantAir
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Diving into a giant (GiantAir; docs/space.md: giants as thick air): its air's pressure, its drag, and what it crushes. */
@Suppress("unused")
class GiantAirGameTest {
	/**
	 * A ship (a 5 × 5 × 5 block of iron) and a pig in a frame going round Jupiter at orbit's speed, two scale heights over
	 * its one atmosphere: the air's as thick there as it should be, and slows the frame as fast as it should, the ship left where it was in
	 * it. Then held where there's half what ships bear: none of it's lost. And at three times that: it loses blocks, and the pig's hurt.
	 */
	@GameTest(template = SMALL, batch = "astronautics_giant_air", timeoutTicks = 500)
	fun GameTestHelper.divesIntoJupiter() {
		val server = level.server
		val forced = ArrayList<ChunkPos>()
		val problems = ArrayList<String>()
		lateinit var frame: LocalFrames.Frame
		lateinit var inside: ServerLevel
		lateinit var pig: LivingEntity
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val jupiter = play.bodies.first { it.name == "Jupiter" }
		val key = SphereFrames.mapKey(galaxy.home.id, jupiter.path)
		val grid = Grid.scale(galaxy, key)
		val radius = SphereFrames.trueRadius(jupiter)
		val limit = AstronauticsConfig.Server.Giants.crushPressure
		var tick = 0
		var fast = 0.0
		var past = 0.0

		fun place() = GiantAir.place(galaxy, frame, LocalFrames.now(server))!!
		fun hold(pressure: Double) {
			val r = radius - ln(pressure) * GiantAir.scale(jupiter)
			val wind = 2.0 * Math.PI / SphereFrames.day(jupiter) * r
			LocalFrames.hold(server, frame, doubleArrayOf(r / grid, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -wind / grid))
		}
		fun blocks(): Int {
			val ship = LocalFrames.ships(inside).firstOrNull() ?: return 0
			val box = ship.plot.boundingBox
			return BlockPos.betweenClosedStream(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).filter { inside.getBlockState(it).`is`(Blocks.IRON_BLOCK) }.count().toInt()
		}
		onEachTick {
			tick++
			when (tick) {
				1 -> {
					for (f in LocalFrames.frames(server).toList()) LocalFrames.remove(server, f.id)
					val r = radius + 2.0 * GiantAir.scale(jupiter)
					fast = sqrt(SphereFrames.gm(jupiter) / r)
					val (f, l) = LocalFrames.make(server, key, doubleArrayOf(r / grid, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 0.0))
					frame = f; inside = l
					for (x in -2..2) for (z in -2..2) { inside.setChunkForced(x, z, true); forced += ChunkPos(x, z) }
					hold(1.0e-9)
				}
				30 -> {
					val all = ArrayList<BlockPos>()
					for (x in -2..2) for (y in -2..2) for (z in -2..2) BlockPos(x, y, z).also { inside.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); all += it }
					SubLevelAssemblyHelper.assembleBlocks(inside, BlockPos.ZERO, all, BoundingBox3i(all.first(), all.last()))
					pig = EntityType.PIG.create(inside)!!.also { it.setNoAi(true); it.isNoGravity = true; it.moveTo(12.5, 0.0, 0.5); inside.addFreshEntity(it) }
				}
				40 -> {
					if (blocks() != 125) problems += "a ship of ${blocks()} blocks made, not 125"
					val r = radius + 2.0 * GiantAir.scale(jupiter)
					frame.fall = Conic(doubleArrayOf(r / grid, 0.0, 0.0), doubleArrayOf(0.0, 0.0, fast / grid),
						LocalFrames.pull(server, key), LocalFrames.now(server))
				}
				42 -> {
					val air = DimensionPhysicsData.getAirPressure(inside, Vector3d())
					if (abs(air - exp(-2.0)) > 0.02) problems += "air $air two scale heights up"
					past = place().wind.length()
				}
				160 -> {
					val left = place().wind.length()
					val ship = LocalFrames.ships(inside).singleOrNull()
					// (As the square of its speed: what's left's one over it grown by as much each second. 25 square blocks of it, by its mass.)
					val should = 1.0 / (1.0 / past + 6.0e-4 * 25.0 / (ship?.massTracker?.mass ?: 1.0) * exp(-2.0) * (160 - 42) / 20.0)
					CreateAstronautics.LOGGER.info("Giant air: from {} blocks a second past it, {} after six seconds ({} reckoned), {} scale heights up", past, left, should, place().height)
					if (abs(left - should) > 0.05 * should) problems += "going $left through the air, not $should"
					if (ship == null || ship.logicalPose().position().length() > 16.0) problems += "the ship's at ${ship?.logicalPose()?.position()}"
					hold(0.5 * limit)
				}
				220 -> {
					CreateAstronautics.LOGGER.info("Giant air: at {} atmospheres, {} blocks, the pig at {}", Giant.pressure(place().height), blocks(), pig.health)
					if (blocks() != 125) problems += "${blocks()} blocks left where it bears it"
					if (pig.health < pig.maxHealth) problems += "the pig's hurt where it bears it"
					hold(3.0 * limit)
				}
				290 -> {
					CreateAstronautics.LOGGER.info("Giant air: at {} atmospheres, {} blocks, the pig {}", Giant.pressure(place().height), blocks(), if (pig.isAlive) "at ${pig.health}" else "dead")
					if (blocks() > 115) problems += "${blocks()} blocks left past what it bears"
					if (pig.isAlive && pig.health >= pig.maxHealth) problems += "the pig's unhurt past what it bears"
					for (c in forced) inside.setChunkForced(c.x, c.z, false)
					LocalFrames.remove(server, frame.id)
					assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
					succeed()
				}
			}
		}
	}
}
