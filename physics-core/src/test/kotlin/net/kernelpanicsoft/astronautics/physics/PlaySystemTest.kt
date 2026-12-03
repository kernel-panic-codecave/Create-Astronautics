package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitPrediction
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitState
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayOrbit
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Star systems laid out for play (PlaySystem): globes that fit, moons that can be reached, Kepler throughout. */
class PlaySystemTest {
	private val galaxy = Galaxy(GalaxyParameters(42L, GalaxyPresets.byId("milky_way")!!, stars = 1e4))
	private val scale = PlayScale()

	private fun dist(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))

	@Test
	fun theHomeSystemPlays() {
		val sol = PlaySystem(galaxy.system(galaxy.home), scale)
		val sun = sol.stars[0]
		val earth = sol.bodies.single { it.body?.overworld == true }
		val moon = sol.bodies.single { it.name == "Moon" }
		val jupiter = sol.bodies.single { it.name == "Jupiter" }
		println("Sun ${"%.1f".format(sun.radius)} blocks, GM ${"%.0f".format(sun.gm)}; Earth ${"%.1f".format(earth.radius)} blocks, GM ${"%.1f".format(earth.gm)}, reach ${"%.0f".format(earth.reach)}, year ${"%.0f".format(earth.orbit!!.period)} s; " +
			"Moon ${"%.1f".format(moon.radius)} blocks at ${"%.0f".format(moon.orbit!!.a)}, month ${"%.0f".format(moon.orbit!!.period)} s; Jupiter ${"%.1f".format(jupiter.radius)} blocks, reach ${"%.0f".format(jupiter.reach)}")
		assertEquals(37.0, sun.radius, 1.0)
		assertEquals(24.0, earth.radius, 0.5)
		// (A year at 1 AU round the Sun: the scale's.)
		assertEquals(scale.yearSeconds, earth.orbit!!.period, 0.02 * scale.yearSeconds)
		// (Low orbit round Earth: under its sphere of influence, above its globe.)
		assertTrue(earth.reach >= 10.0 * earth.radius - 1e-6)
		assertTrue(moon.orbit!!.a > earth.radius + moon.radius && moon.orbit!!.a < earth.reach)
		// (The Sun outside its horizon, at c = 64: 2 GM / c².)
		assertTrue(2.0 * sun.gm / (64.0 * 64.0) < sun.radius)
	}

	@Test
	fun everySystemFits() {
		val stars = galaxy.near(galaxy.radius * 0.35, 0.0, 0.0, 60.0)
		var systems = 0
		var moons = 0
		for (star in stars) {
			val play = PlaySystem(galaxy.system(star), scale)
			systems++
			val innermost = play.bodies.filter { it.parent?.star == 0 }.minOfOrNull { it.orbit!!.a * (1.0 - it.orbit!!.e) } ?: continue
			assertTrue(play.stars[0].radius < innermost, "${play.system.name}: its star's globe reaches its innermost planet")
			for (body in play.bodies) {
				if (body.star >= 0) continue
				val o = body.orbit!!
				val parent = body.parent!!
				assertTrue(o.a * (1.0 - o.e) > parent.radius + body.radius, "$body's globe hits ${parent}'s")
				assertTrue(body.reach >= (if (parent.star == 0) PlayScale.PLANET_REACH else PlayScale.MOON_REACH) * body.radius - 1e-6, "$body's reach ${body.reach} for its globe ${body.radius}")
				if (parent.star != 0) {
					moons++
					assertTrue(o.a < parent.reach, "$body orbits outside ${parent}'s reach")
				}
			}
			// (Neighbouring moons' globes apart, at their nearest.)
			for (planet in play.bodies.filter { it.parent?.star == 0 }) {
				val its = play.bodies.filter { it.parent === planet }.sortedBy { it.orbit!!.a }
				for (k in 1 until its.size) {
					val inner = its[k - 1]
					val outer = its[k]
					assertTrue(outer.orbit!!.a * (1.0 - outer.orbit!!.e) - inner.orbit!!.a * (1.0 + inner.orbit!!.e) > inner.radius + outer.radius, "$inner and $outer touch")
				}
			}
		}
		println("$systems systems, $moons moons laid out")
		assertTrue(systems > 20 && moons > 10)
	}

	@Test
	fun orbitsAreKeplers() {
		val orbit = PlayOrbit(500.0, 0.3, 0.2, 1.0, 0.5, 0.7, 120.0)
		val at = DoubleArray(3)
		val before = DoubleArray(3)
		val after = DoubleArray(3)
		val v = DoubleArray(3)
		for (t in listOf(0.0, 100.0, 1234.5, orbit.period * 0.77)) {
			orbit.position(t - 1e-3, before)
			orbit.position(t + 1e-3, after)
			orbit.velocity(t, v)
			for (k in 0..2) assertEquals((after[k] - before[k]) / 2e-3, v[k], 1e-5)
			// (Its elements again from its place and velocity.)
			orbit.position(t, at)
			val state = OrbitState(at, v, orbit.gm)
			assertEquals(orbit.a, state.a, 1e-6 * orbit.a)
			assertEquals(orbit.e, state.e, 1e-9)
			assertEquals(orbit.i, state.inclination, 1e-9)
			assertEquals(orbit.a * (1.0 - orbit.e), state.periapsis, 1e-6 * orbit.a)
			assertEquals(orbit.a * (1.0 + orbit.e), state.apoapsis, 1e-6 * orbit.a)
			assertEquals(orbit.period, state.period, 1e-6 * orbit.period)
			// (Where it says periapsis is, it's at periapsis.)
			orbit.position(t + state.toPeriapsis, at)
			assertEquals(state.periapsis, sqrt(at[0] * at[0] + at[1] * at[1] + at[2] * at[2]), 1e-6 * orbit.a)
			orbit.position(t + state.toApoapsis, at)
			assertEquals(state.apoapsis, sqrt(at[0] * at[0] + at[1] * at[1] + at[2] * at[2]), 1e-6 * orbit.a)
		}
	}

	@Test
	fun lowEarthOrbitHolds() {
		// A body put in a circular orbit just above Earth's globe, then pulled by every body of the system (on their
		// rails) for three of its laps: still round Earth, its height within a fifth.
		val sol = PlaySystem(galaxy.system(galaxy.home), scale)
		val earth = sol.bodies.single { it.body?.overworld == true }
		val t0 = 1000.0
		val centre = DoubleArray(3)
		val drift = DoubleArray(3)
		sol.position(earth, t0, centre)
		sol.velocity(earth, t0, drift)
		val height = 1.5 * earth.radius
		val speed = sqrt(earth.gm / height)
		val x = doubleArrayOf(centre[0] + height, centre[1], centre[2])
		val v = doubleArrayOf(drift[0], drift[1], drift[2] - speed)
		val lap = 2.0 * PI * height / speed
		val dt = lap / 2000.0
		val at = DoubleArray(3)
		fun pull(x: DoubleArray, t: Double, out: DoubleArray) {
			out.fill(0.0)
			for (body in sol.bodies) {
				sol.position(body, t, at)
				val d = dist(x, at)
				for (k in 0..2) out[k] += body.gm * (at[k] - x[k]) / (d * d * d)
			}
		}
		val acc = DoubleArray(3)
		var t = t0
		var lo = Double.MAX_VALUE
		var hi = 0.0
		pull(x, t, acc)
		repeat(6000) {
			// (Leapfrog: kick, drift, kick.)
			for (k in 0..2) v[k] += 0.5 * dt * acc[k]
			for (k in 0..2) x[k] += dt * v[k]
			t += dt
			pull(x, t, acc)
			for (k in 0..2) v[k] += 0.5 * dt * acc[k]
			sol.position(earth, t, centre)
			val r = dist(x, centre)
			lo = minOf(lo, r)
			hi = maxOf(hi, r)
		}
		println("low Earth orbit at ${"%.1f".format(height)} blocks, a lap ${"%.0f".format(lap)} s: ${"%.2f".format(lo)} to ${"%.2f".format(hi)}")
		assertTrue(abs(lo - height) < 0.2 * height && abs(hi - height) < 0.2 * height)
	}

	@Test
	fun predictionsGoWhereOrbitsGo() {
		val sol = PlaySystem(galaxy.system(galaxy.home), scale)
		val earth = sol.bodies.single { it.body?.overworld == true }
		val t = 500.0
		val centre = DoubleArray(3)
		val drift = DoubleArray(3)
		sol.position(earth, t, centre)
		sol.velocity(earth, t, drift)
		val height = 1.5 * earth.radius
		fun from(speed: Double) = OrbitPrediction(sol, doubleArrayOf(centre[0] + height, centre[1], centre[2]),
			doubleArrayOf(drift[0], drift[1], drift[2] - speed), t, 64.0)
		val circular = from(sqrt(earth.gm / height))
		val first = circular.points.first()
		val last = circular.points.last()
		val closes = dist(first, last)
		println("circular: ${circular.ends} round ${circular.reference} in ${circular.points.size} points, back within ${"%.2f".format(closes)} blocks; e ${"%.3f".format(circular.state.e)}")
		assertEquals(earth, circular.reference)
		assertEquals(OrbitPrediction.End.LAP, circular.ends)
		// (Not quite closed: the Moon's and Sun's pulls, and GR's 1 + 6Φ against a speed set by Newton's.)
		assertTrue(closes < 0.2 * height)
		assertTrue(circular.points.size < 2000, "${circular.points.size} steps for a lap")
		// (Too slow: down onto Earth.)
		val falling = from(0.3 * sqrt(earth.gm / height))
		assertEquals(OrbitPrediction.End.HIT, falling.ends)
		assertEquals(earth, falling.hit)
		// (Past escape: unbound round Earth, off till the time's out.)
		val escaping = from(2.0 * sqrt(2.0 * earth.gm / height))
		assertTrue(escaping.state.e > 1.0 && escaping.ends == OrbitPrediction.End.TIME)
	}
}
