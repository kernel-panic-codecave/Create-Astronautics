package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.FrameCrossing
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import kotlin.math.abs
import kotlin.math.sqrt

/** A sphere of influence's edge crossed by a frame (FrameCrossing): its map changed, nothing in it moved. */
@Suppress("unused")
class SphereEdgeGameTest {
	/**
	 * A frame in Earth's map just inside its reach, going out at [OUT] true blocks a second: it's soon in home's system's
	 * map, where it is and how it goes there Earth's place and velocity and its own over the grids' ratio (the same
	 * place, the same motion: within a block and [OUT]'s 0.1%). Sent back in, it's in Earth's map again, going in.
	 */
	@GameTest(template = SMALL, batch = "astronautics_sphere_edge", timeoutTicks = 400)
	fun GameTestHelper.frameOutOfASphereAndBack() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val star = galaxy.home.id
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val earth = play.bodies.single { it.body?.overworld == true }
		val map = SphereFrames.mapKey(star, earth.path)
		val system = SystemDimensions.key(star)
		val grid = Grid.scale(galaxy, map)
		val edge = SphereFrames.reachTrue(earth)
		val problems = ArrayList<String>()
		// (Just inside, on +x, going out: past the 1% the way out waits for within a few seconds' crossings.)
		val r0 = (1.01 * edge - 2.0 * OUT) / grid
		val t0 = SystemBodies.seconds(level)
		val (frame, _) = LocalFrames.make(server, map, doubleArrayOf(r0, 0.0, 0.0), doubleArrayOf(OUT / grid, 0.0, 0.0))
		val before = FrameCrossing.crossings
		var stage = 0
		var since = 0
		var tick = 0
		fun done() {
			LocalFrames.remove(server, frame.id)
			assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
			succeed()
		}
		onEachTick {
			tick++
			val t = SystemBodies.seconds(level)
			when (stage) {
				0 -> {
					if (frame.parent != system) {
						if (tick > 200) { problems += "never went out: in ${frame.parent.location()}"; stage = 9; done() }
						return@onEachTick
					}
					// (Where it is and how it goes in the system, against where it'd be from Earth there.)
					val r = DoubleArray(3)
					val v = DoubleArray(3)
					frame.at(t, r, v)
					val e = DoubleArray(3).also { play.position(earth, t, it) }
					val ev = DoubleArray(3).also { play.velocity(earth, t, it) }
					val g = SphereFrames.SYSTEM_GRID
					val off = DoubleArray(3) { (r[it] - e[it]) * g }
					val rel = DoubleArray(3) { (v[it] - ev[it]) * g }
					val out = sqrt(off.sumOf { it * it })
					val speed = sqrt(rel.sumOf { it * it })
					CreateAstronautics.LOGGER.info("Sphere edge: out into the system {} from Earth (its reach {}), going {} from it", out, edge, rel.toList())
					if (out < edge || out > 1.02 * edge + OUT * (t - t0)) problems += "out $out from Earth, its reach $edge"
					// (Earth's pull barely slows it, so far out, in seconds.)
					if (abs(speed - OUT) > 0.01 * OUT || rel[0] < 0.99 * speed) problems += "going ${rel.toList()} from Earth, not $OUT out along x"
					// (Back in: the other way, as fast.)
					LocalFrames.reparent(server, frame, system, r, DoubleArray(3) { ev[it] - (v[it] - ev[it]) })
					stage = 1
					since = tick
				}
				1 -> {
					if (frame.parent != map) {
						if (tick - since > 200) { problems += "never came back in: in ${frame.parent.location()}"; stage = 9; done() }
						return@onEachTick
					}
					val r = DoubleArray(3)
					val v = DoubleArray(3)
					frame.at(t, r, v)
					val inside = sqrt(r.sumOf { it * it }) * grid
					CreateAstronautics.LOGGER.info("Sphere edge: back in Earth's map {} from it, going {}", inside, v.map { it * grid })
					if (inside > edge) problems += "back in $inside from Earth, past its reach $edge"
					if (v[0] * grid > -0.99 * OUT) problems += "back in going ${v.map { it * grid }}, not in at $OUT"
					if (FrameCrossing.crossings - before < 2) problems += "${FrameCrossing.crossings - before} crossings counted"
					stage = 9
					done()
				}
			}
		}
	}

	companion object {
		/** How fast the frame goes out (true blocks a second). */
		const val OUT = 1_000_000.0
	}
}
