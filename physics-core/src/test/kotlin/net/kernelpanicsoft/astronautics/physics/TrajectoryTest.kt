package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Trajectory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Planned paths (Trajectory): where conics reach a distance, burns, and going on round the next body from the same place. */
class TrajectoryTest {
	private val galaxy = Galaxy(GalaxyParameters(42L, GalaxyPresets.byId("milky_way")!!, stars = 1e4))
	private val sol = PlaySystem(galaxy.system(galaxy.home), PlayScale(blocksPerAu = 23_481.0, earthGlobe = 1.0, surfaceGravity = 1.0, helio = 3.8, trueLayout = true))
	private val earth = sol.bodies.single { it.body?.overworld == true }
	private val moon = sol.bodies.single { it.name == "Moon" }

	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })
	private fun Conic.r(t: Double) = DoubleArray(3).also { at(t, it, null) }
	private fun Conic.v(t: Double) = DoubleArray(3).also { at(t, null, it) }

	/** Where [arc] has it at [t], and how it's going, from the star. */
	private fun of(arc: Trajectory.Arc, t: Double): Pair<DoubleArray, DoubleArray> {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		sol.position(arc.body, t, r)
		sol.velocity(arc.body, t, v)
		val at = arc.conic.r(t)
		val going = arc.conic.v(t)
		return DoubleArray(3) { r[it] + at[it] } to DoubleArray(3) { v[it] + going[it] }
	}

	/** A low circle round Earth, two of its radii out, in the Moon's plane, starting [part] of the way round. */
	private fun low(part: Double): Pair<DoubleArray, DoubleArray> {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val t = part * moon.orbit!!.period
		moon.orbit!!.position(t, r)
		moon.orbit!!.velocity(t, v)
		val out = DoubleArray(3) { r[it] / length(r) }
		val along = (0..2).sumOf { v[it] * out[it] }
		val round = DoubleArray(3) { v[it] - along * out[it] }
		val speed = sqrt(earth.gm / 2.0)
		return DoubleArray(3) { 2.0 * out[it] } to DoubleArray(3) { speed * round[it] / length(round) }
	}

	@Test
	fun conicsReachDistances() {
		val r = doubleArrayOf(2.0, 0.3, -0.5)
		for (speed in listOf(0.0, 0.3, 0.6, 0.95, 1.2, 2.0)) for (radial in listOf(-0.4, 0.0, 0.4)) {
			val conic = Conic(r, doubleArrayOf(radial, 0.1 * speed, speed), 1.0, 5.0)
			val lap = if (conic.period.isFinite()) conic.period else 50.0
			// (Its nearest: at its periapsis, where it's told to be.)
			if (conic.periapsis > 0.01) assertEquals(conic.periapsis, length(conic.r(conic.periapsisAt)), 1e-6)
			for (part in listOf(0.2, 0.5, 0.8)) {
				val far = if (conic.period.isFinite()) conic.periapsis + part * (conic.apoapsis - conic.periapsis) else conic.periapsis + 5.0 * part
				if (conic.eccentricity < 1e-3 || far < 0.05) continue
				for (outwards in listOf(true, false)) {
					val t = conic.reaches(far, 5.0, outwards)
					// (By looking: the first time it's past it that way.)
					val step = lap / 200_000
					val seen = generateSequence(5.0) { it + step }.takeWhile { it < 5.0 + 1.0001 * lap }.zipWithNext().firstOrNull { (a, b) ->
						val x = length(conic.r(a)); val y = length(conic.r(b))
						if (outwards) x < far && y >= far else x > far && y <= far
					}
					if (seen == null) assertTrue(t.isInfinite() || t > 5.0 + lap - 2 * step, "never seen at $far, told $t")
					else assertEquals(seen.second, t, 3 * step, "speed $speed radial $radial at $far outwards $outwards")
				}
			}
		}
	}

	@Test
	fun burnsChangeTheOrbit() {
		// (Out to ten radii and made a circle there; then tipped over a quarter turn's way.)
		val (r, v) = low(0.0)
		val low = length(v)
		val transfer = sqrt(2.0 * earth.gm * (1 / 2.0 - 1 / 12.0))
		val half = PI * sqrt(6.0 * 6.0 * 6.0 / earth.gm)
		val arrived = sqrt(2.0 * earth.gm * (1 / 10.0 - 1 / 12.0))
		val circle = sqrt(earth.gm / 10.0)
		val path = Trajectory(sol, earth, r, v, 0.0, listOf(Burn(10.0, prograde = transfer - low), Burn(10.0 + half, prograde = circle - arrived), Burn(20.0 + half, normal = 0.1 * circle)))
		assertEquals(3, path.burnt)
		assertEquals(listOf(Trajectory.End.BURN, Trajectory.End.BURN, Trajectory.End.BURN), path.arcs.take(3).map { it.end })
		assertEquals(10.0, path.arcs[1].conic.apoapsis, 1e-6)
		assertEquals(10.0, path.arcs[2].conic.periapsis, 1e-6)
		assertTrue(path.arcs[2].conic.eccentricity < 1e-6)
		val before = path.arcs[2].conic.v(path.arcs[2].to)
		val after = path.arcs[3].conic.v(path.arcs[3].from)
		assertEquals(0.1 * circle, length(DoubleArray(3) { after[it] - before[it] }), 1e-9)
		assertEquals(0.0, (0..2).sumOf { (after[it] - before[it]) * before[it] }, 1e-9)
		// (Radial is away from it.)
		val push = Burn(0.0, radial = 1.0).change(r, v)
		assertTrue((0..2).sumOf { push[it] * r[it] } > 1.9)
	}

	@Test
	fun fallsIntoTheMoonsPull() {
		val reach = moon.orbit!!.a
		val transfer = sqrt(2.0 * earth.gm * (1 / 2.0 - 1 / (2.0 + reach)))
		var met = 0
		for (n in 0 until 24) {
			val (r, v) = low(n / 24.0)
			val path = Trajectory(sol, earth, r, v, 0.0, listOf(Burn(0.0, prograde = transfer - length(v))))
			val arc = path.arcs[1]
			// (By looking, closely: the first it's in the Moon's reach.)
			val step = (arc.conic.period) / 40_000
			val seen = generateSequence(0.0) { it + step }.takeWhile { it < arc.conic.period }.firstOrNull { t ->
				val there = DoubleArray(3).also { moon.orbit!!.position(t, it) }
				length(arc.conic.r(t).let { a -> DoubleArray(3) { a[it] - there[it] } }) < moon.reach
			}
			if (seen == null) assertTrue(arc.end != Trajectory.End.IN, "$n: into ${arc.next} unseen")
			else {
				met++
				assertEquals(Trajectory.End.IN, arc.end, "$n")
				assertEquals(moon, arc.next)
				assertTrue(abs(arc.to - seen) <= 2 * step, "$n: at ${arc.to}, seen $seen")
			}
			unbroken(path)
		}
		println("Moon met from $met of 24 places")
		assertTrue(met in 1..23)
	}

	@Test
	fun leavesForTheSun() {
		val (r, v) = low(0.3)
		val path = Trajectory(sol, earth, r, v, 0.0, listOf(Burn(100.0, prograde = 0.6 * length(v))))
		println("Leaving: ${path.arcs.joinToString { "${it.body} ${it.end} ${it.to}" }}")
		assertTrue(path.arcs.any { it.end == Trajectory.End.OUT && it.body === earth && it.next === sol.stars[0] })
		assertEquals(sol.stars[0], path.arcs.last { it.end != Trajectory.End.IN }.body.let { b: PlayBody -> if (b === earth) sol.stars[0] else b })
		unbroken(path)
		// (Straight down: it's told it hits.)
		val down = Trajectory(sol, earth, r, DoubleArray(3), 0.0)
		assertEquals(Trajectory.End.HIT, down.arcs.single().end)
		assertEquals(earth.radius, length(down.arcs[0].conic.r(down.arcs[0].to)), 1e-6)
	}

	/** Run a thousand times as fast as the bodies: the Moon's met near where it was as it left; the way there's the same orbit. */
	@Test
	fun runFastMeetsTheMoonWhereItWas() {
		val transfer = sqrt(2.0 * earth.gm * (1 / 2.0 - 1 / (2.0 + moon.orbit!!.a)))
		var met = 0
		for (n in 0 until 24) {
			val (r, v) = low(n / 24.0)
			val path = Trajectory(sol, earth, r, v, 50.0, listOf(Burn(50.0, prograde = transfer - length(v))), pace = 1000.0, t0 = 7.0)
			assertEquals(7.0, path.clock(50.0))
			val arc = path.arcs[1]
			if (arc.end != Trajectory.End.IN) continue
			met++
			val was = DoubleArray(3).also { moon.orbit!!.position(7.0, it) }
			val at = arc.conic.r(arc.to)
			assertTrue(length(DoubleArray(3) { at[it] - was[it] }) < 1.05 * moon.reach, "$n: met away from where it was")
			// (On round it from the same place, going as it did.)
			val there = DoubleArray(3).also { moon.orbit!!.position(path.clock(arc.to), it) }
			val on = path.arcs[2].conic.r(arc.to)
			assertTrue(length(DoubleArray(3) { at[it] - there[it] - on[it] }) < 1e-6)
			assertEquals(moon.reach, length(on), 1e-3 * moon.reach)
		}
		println("Moon met, run fast, from $met of 24 places")
		assertTrue(met in 1..23)
	}

	/** Each stretch of [path] starts where the last ended, going as it did (but for a burn). */
	private fun unbroken(path: Trajectory) {
		for ((a, b) in path.arcs.zipWithNext()) {
			assertEquals(a.to, b.from)
			val (r, v) = of(a, a.to)
			val (r2, v2) = of(b, b.from)
			assertTrue(length(DoubleArray(3) { r[it] - r2[it] }) < 1e-6, "a jump at ${a.to}")
			if (a.end != Trajectory.End.BURN) assertTrue(length(DoubleArray(3) { v[it] - v2[it] }) < 1e-6, "a kick at ${a.to}")
		}
	}
}
