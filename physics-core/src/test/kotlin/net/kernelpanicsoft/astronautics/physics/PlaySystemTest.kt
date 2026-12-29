package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitPrediction
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitState
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayOrbit
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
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
		assertEquals(scale.earthGlobe, earth.radius, 0.05 * scale.earthGlobe)
		assertEquals(scale.blocksPerAu, earth.orbit!!.a, 0.02 * scale.blocksPerAu)
		// (Low orbit √(g R); at 1 AU, twice that.)
		val low = sqrt(earth.gm / earth.radius)
		assertEquals(sqrt(scale.surfaceGravity * scale.earthGlobe), low, 0.05 * low)
		assertEquals(2.0 * low, sqrt(sun.gm / earth.orbit!!.a), 0.05 * low)
		// (Low orbit round Earth: under its sphere of influence, above its globe.)
		assertTrue(earth.reach >= PlayScale.PLANET_REACH * earth.radius - 1e-6)
		assertTrue(moon.orbit!!.a > earth.radius + moon.radius && moon.orbit!!.a < earth.reach)
		// (The Sun well outside its horizon: 2 GM / c².)
		assertTrue(PlayScale.STAR_COMPACTNESS * 2.0 * sun.gm / (scale.c * scale.c) <= sun.radius + 1e-6)
	}

	/**
	 * The home system laid out true (PlayScale.trueLayout, docs/space.md: real proportions), in Earth radii and true
	 * units: Earth at 23 481 of its radii from the Sun, its sphere of influence some 145, the Moon 60 out inside it and its
	 * own reach clear of Earth; Earth against the Sun about 3·10⁻⁶ (low orbit and the year as real against each other);
	 * Vulkan an eighth of Earth with Earth's surface gravity; nothing compressed.
	 */
	@Test
	fun theHomeSystemTrue() {
		val earthRadius = 1.0
		val true_ = PlayScale(blocksPerAu = 23_481.0, earthGlobe = earthRadius, surfaceGravity = 1.0, helio = 3.8, trueLayout = true)
		val sol = PlaySystem(galaxy.system(galaxy.home), true_)
		val earth = sol.bodies.single { it.body?.overworld == true }
		val moon = sol.bodies.single { it.name == "Moon" }
		val sun = sol.stars[0]
		val vulkan = sol.bodies.singleOrNull { it.body?.nether == true }
		println("True: Earth at ${"%.0f".format(earth.orbit!!.a)} radii, reach ${"%.1f".format(earth.reach)}; Moon at ${"%.1f".format(moon.orbit!!.a)}, radius ${"%.3f".format(moon.radius)}, reach ${"%.2f".format(moon.reach)}; " +
			"Earth/Sun ${earth.gm / sun.gm}; Vulkan ${vulkan?.let { "%.3f radius, low orbit %.3f of Earth's".format(it.radius, sqrt(it.gm / it.radius)) }}; compression ${sol.compression}")
		assertEquals(23_481.0, earth.orbit!!.a, 0.03 * 23_481.0)
		assertEquals(145.0, earth.reach, 15.0)
		assertEquals(60.3, moon.orbit!!.a, 3.0)
		assertTrue(moon.orbit!!.a + moon.reach < earth.reach, "the Moon's sphere inside Earth's")
		assertEquals(3.0e-6, earth.gm / sun.gm, 0.3e-6)
		assertEquals(1.0, sol.compression)
		vulkan?.let {
			assertEquals(earthRadius / PlayScale.NETHER_SCALE, it.radius, 1e-9)
			// (Its surface's gravity Earth's: GM / R² the same.)
			assertEquals(earth.gm / (earth.radius * earth.radius), it.gm / (it.radius * it.radius), 1e-9)
		}
	}

	/**
	 * Planets turn as both sides reckon it from play time (PlaySystem.spin): Earth once an overworld day, a quarter
	 * turn a quarter day on, wrapped into one turn however long the world's run; others between 3 and 20 minutes.
	 */
	@Test
	fun planetsTurn() {
		val sol = PlaySystem(galaxy.system(galaxy.home), scale)
		val earth = sol.bodies.single { it.body?.overworld == true }
		assertEquals(1200.0, sol.day(earth))
		assertEquals(PI / 2.0, sol.spin(earth, 300.0), 1e-9)
		assertEquals(PI / 2.0, sol.spin(earth, 1200.0 * 1_000_000 + 300.0), 1e-6)
		for (body in sol.bodies) {
			if (body.star >= 0) continue
			assertTrue(sol.day(body) in 180.0..1200.0, "${body.name}'s day is ${sol.day(body)} s")
			for (t in listOf(0.0, 77.7, 1e7)) assertTrue(sol.spin(body, t) in 0.0..(2.0 * PI), "${body.name} turned ${sol.spin(body, t)} at $t")
		}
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
	fun systemsFitTheirRoom() {
		// Compressed past 1 AU to fit the room their cells give them (a typical cell's: ~2·10⁶ blocks).
		val room = 2.0e6
		val fitted = PlayScale(room = room)
		val sol = PlaySystem(galaxy.system(galaxy.home), fitted)
		val names = listOf("Earth", "Jupiter", "Neptune")
		println("Sol in $room: power ${"%.3f".format(sol.compression)}, boundary ${"%.0f".format(sol.boundary)}; " +
			sol.bodies.filter { it.name in names }.joinToString { "$it at ${"%.0f".format(it.orbit!!.a)}, year ${"%.0f".format(it.orbit!!.period / 60.0)} min, ${"%.0f".format(it.orbit!!.a * 2.0 * PI / it.orbit!!.period)} blocks/s" })
		for (star in galaxy.near(galaxy.radius * 0.35, 0.0, 0.0, 60.0)) {
			val play = PlaySystem(galaxy.system(star), fitted)
			assertTrue(play.boundary <= room * 1.0001, "${play.system.name}: boundary ${play.boundary}")
			// (Within 1 AU, uncompressed: in order, and the same.)
			assertEquals(0.5 * fitted.blocksPerAu, play.distance(0.5), 1e-6)
		}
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
			doubleArrayOf(drift[0], drift[1], drift[2] - speed), t, scale.c)
		val circular = from(sqrt(earth.gm / height))
		val first = circular.points.first()
		val last = circular.points.last()
		val closes = dist(first, last)
		println("circular: ${circular.ends} round ${circular.reference} in ${circular.points.size} points, back within ${"%.2f".format(closes)} blocks; e ${"%.3f".format(circular.state.e)}")
		assertEquals(earth, circular.reference)
		assertEquals(OrbitPrediction.End.LAP, circular.ends)
		// (Not quite closed: the Moon's and Sun's pulls, and GR's 1 + 6Φ against a speed set by Newton's:
		// 0.05 to 0.28 of its height, by where round Earth it starts, either way round.)
		assertTrue(closes < 0.3 * height)
		assertTrue(circular.points.size < 2000, "${circular.points.size} steps for a lap")
		// (Too slow: down onto Earth.)
		val falling = from(0.3 * sqrt(earth.gm / height))
		assertEquals(OrbitPrediction.End.HIT, falling.ends)
		assertEquals(earth, falling.hit)
		// (Past escape: unbound round Earth, off till the time's out; west, the other way being into the Sun just then.)
		val escaping = from(-2.0 * sqrt(2.0 * earth.gm / height))
		assertTrue(escaping.state.e > 1.0 && escaping.ends == OrbitPrediction.End.TIME)
	}

	/** Neutron stars and black holes laid out true: their horizons' size by their pull, and the galaxy's core a system of its own round one. */
	@Test
	fun compactBodiesAreTheirTrueSize() {
		val true_ = PlayScale(blocksPerAu = 23_481.0, earthGlobe = 1.0, surfaceGravity = 1.0, helio = 3.8, trueLayout = true, c = 85_000.0)
		var holes = 0
		var neutron = 0
		var dwarfs = 0
		for (star in galaxy.near(0.0, 0.0, 0.0, 0.15 * galaxy.radius)) {
			val play = PlaySystem(galaxy.system(star), true_)
			for (body in play.stars) {
				val horizon = 2.0 * body.gm / (true_.c * true_.c)
				when (body.kind) {
					StellarKind.BLACK_HOLE -> { holes++; assertEquals(1.0, body.radius / horizon, 1e-9) }
					StellarKind.NEUTRON_STAR -> { neutron++; assertTrue(body.radius / horizon in 2.0..3.0, "a neutron star ${body.radius / horizon} horizons across") }
					// (A white dwarf's about Earth's size.)
					StellarKind.WHITE_DWARF -> { dwarfs++; assertTrue(body.radius in 0.5..3.0, "a white dwarf of ${body.radius} Earths") }
					else -> {}
				}
			}
		}
		println("$holes black holes, $neutron neutron stars, $dwarfs white dwarfs")
		assertTrue(holes > 0 && neutron > 0 && dwarfs > 0)
		val star = galaxy.star(StarId.CORE)!!
		val core = PlaySystem(galaxy.system(star), true_)
		assertEquals(StellarKind.BLACK_HOLE, core.stars.single().kind)
		assertEquals(1.0, core.stars.single().gm / (true_.sunPull * galaxy.core.mass), 1e-9)
		assertTrue(core.boundary > 1000.0 * core.stars.single().radius)
		assertEquals(StarId.CORE, galaxy.lookup("core")?.id)
		assertEquals(0.0, galaxy.position(star, 1e6).sumOf { abs(it) }, 1e-9)
	}
}
