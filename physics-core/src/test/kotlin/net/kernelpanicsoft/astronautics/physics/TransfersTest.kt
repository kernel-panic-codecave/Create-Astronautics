package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Falling
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.Lambert
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Route
import net.kernelpanicsoft.astronautics.physics.galaxy.Voyage
import net.kernelpanicsoft.astronautics.physics.galaxy.Trajectory
import net.kernelpanicsoft.astronautics.physics.galaxy.Transfers
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Ways found (Transfers), each flown out by Trajectory to see where it really goes. */
class TransfersTest {
	private val galaxy = Galaxy(GalaxyParameters(42L, GalaxyPresets.byId("milky_way")!!, stars = 1e4))
	private val sol = PlaySystem(galaxy.system(galaxy.home), PlayScale(blocksPerAu = 23_481.0, earthGlobe = 1.0, surfaceGravity = 1.0, helio = 3.8, trueLayout = true))
	private val earth = sol.bodies.single { it.body?.overworld == true }
	private fun body(name: String) = sol.bodies.single { it.name == name }
	private val moon = body("Moon")
	private val ways = Transfers(sol)

	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })
	private fun apart(a: DoubleArray, b: DoubleArray) = length(DoubleArray(3) { a[it] - b[it] })

	/** A circle round [body], [high] of its radii out, [tilt] from the system's plane, [part] of the way round. */
	private fun low(body: PlayBody, high: Double, part: Double, tilt: Double = 0.1, t: Double = 100.0): Falling {
		val d = high * body.radius
		val a = 2 * PI * part
		val speed = sqrt(body.gm / d)
		// (Round the north, y, by the right hand: from x toward -z.)
		return Falling(body, doubleArrayOf(d * cos(a), d * sin(a) * sin(tilt), -d * sin(a) * cos(tilt)),
			doubleArrayOf(-speed * sin(a), speed * cos(a) * sin(tilt), -speed * cos(a) * cos(tilt)), t)
	}

	/** Where [route] really ends: its last burn's circle. */
	private fun flown(from: Falling, route: Route): Trajectory {
		val path = Trajectory(sol, from.body, from.r, from.v, from.t, route.burns, 4)
		assertEquals(route.burns.size, path.burnt, "burns come to: ${path.arcs.joinToString { "${it.body} ${it.end}" }}")
		return path
	}

	private fun ends(from: Falling, route: Route, body: PlayBody, radius: Double) {
		val last = flown(from, route).let { path -> path.arcs[path.arcs.indexOfLast { it.end == Trajectory.End.BURN } + 1] }
		assertSame(body, last.body)
		assertEquals(radius, last.conic.periapsis, 2e-3 * radius, "how high")
		assertTrue(last.conic.eccentricity < 1e-2, "no circle: ${last.conic.eccentricity}")
	}

	@Test
	fun lambertGoesFromPlaceToPlace() {
		val random = Random(4)
		var found = 0
		repeat(2000) {
			fun some(by: Double) = DoubleArray(3) { by * (random.nextDouble() * 2 - 1) }
			val r = some(3.0); val v = some(0.9)
			if (length(r) < 0.5) return@repeat
			val conic = Conic(r, v, 1.0, 0.0)
			if (conic.periapsis < 0.02) return@repeat
			val time = (if (conic.period.isFinite()) conic.period.coerceAtMost(60.0) else 20.0) * (0.05 + 0.9 * random.nextDouble())
			val r2 = DoubleArray(3); val v2 = DoubleArray(3)
			conic.at(time, r2, v2)
			val got = assertNotNull(Lambert.solve(r, r2, time, 1.0, Burn.axes(r, v)[1]), "none for $time of ${conic.period}")
			assertTrue(apart(got.first, v) < 1e-5 * (1 + length(v)), "${got.first.toList()} for ${v.toList()}")
			assertTrue(apart(got.second, v2) < 1e-5 * (1 + length(v2)))
			found++
		}
		println("Lambert: $found")
		assertTrue(found > 1000)
	}

	@Test
	fun circlesAndHeights() {
		val low = low(earth, 1.04, 0.3)
		for (radius in listOf(1.02, 1.5, 6.6)) {
			val route = assertNotNull(ways.height(low, radius, 0.5))
			ends(low, route, earth, radius)
		}
		val r = low.r
		val lop = Falling(earth, r, DoubleArray(3) { low.v[it] * 1.2 + 0.1 * r[it] }, 100.0)
		val conic = Conic(lop.r, lop.v, earth.gm, 100.0)
		ends(lop, assertNotNull(ways.circle(lop, true)), earth, conic.apoapsis)
		assertTrue(ways.circle(lop, false)?.let { ends(lop, it, earth, conic.periapsis); true } ?: (conic.periapsis <= 1.0))
		ends(lop, assertNotNull(ways.height(lop, 3.0)), earth, 3.0)
	}

	private fun timed(what: String, from: Falling, find: () -> Route?): Route {
		find()
		val was = System.nanoTime()
		val route = assertNotNull(find(), what)
		println("%s: %.3f of low orbit's speed in %s, leaving %.1f laps on, %.0f there (%.1f h run a thousand times as fast), found in %.0f ms".format(what, route.size / sqrt(earth.gm / 1.04),
			route.burns.joinToString("+") { "%.3f".format(it.size) }, (route.burns[0].time - from.t) / Conic(from.r, from.v, from.body.gm, 0.0).period, route.arrives - route.burns[0].time, (route.arrives - from.t) * 360 / 3.6e6, (System.nanoTime() - was) / 1e6))
		return route
	}

	@Test
	fun goesToTheMoonAndHome() {
		for (part in listOf(0.0, 0.37, 0.8)) for (tilt in listOf(0.0, 0.1, 0.9)) {
			val from = low(earth, 1.04, part, tilt)
			val high = 1.1 * moon.radius
			ends(from, timed("Moon $part $tilt", from) { ways.go(from, moon, high, 1.0) }, moon, high)
		}
		for (part in listOf(0.0, 0.6)) {
			val from = low(moon, 1.1, part)
			ends(from, timed("home $part", from) { ways.go(from, earth, 1.04, 1.0) }, earth, 1.04)
		}
	}

	@Test
	fun goesToOtherPlanets() {
		for (name in listOf("Mars", "Venus", "Jupiter", "Neptune")) {
			val from = low(earth, 1.04, 0.2)
			val to = body(name)
			val high = 1.1 * to.radius
			ends(from, timed("$name", from) { ways.go(from, to, high, 1.0) }, to, high)
		}
	}

	@Test
	fun correctsItsWay() {
		val from = low(earth, 1.04, 0.37)
		val high = 1.1 * moon.radius
		val route = assertNotNull(ways.go(from, moon, high, 1.0))
		// (Flown a hundredth short: put right a third of the way there.)
		val poor = route.burns[0].let { it.copy(prograde = 0.99 * it.prograde) }
		val coast = Trajectory(sol, earth, from.r, from.v, from.t, listOf(poor), 3).arcs[1]
		val t = coast.from + (route.arrives - coast.from) / 3
		val r = DoubleArray(3); val v = DoubleArray(3)
		coast.conic.at(t, r, v)
		val now = Falling(earth, r, v, t)
		val burn = assertNotNull(ways.correct(now, moon, high, route.arrives)).burns[0]
		println("put right by ${burn.size} after ${route.burns[0].size}")
		// (Little more than going straight for its middle takes.)
		val middle = DoubleArray(3).also { moon.orbit!!.position(route.arrives, it) }
		val straight = assertNotNull(Lambert.solve(r, middle, route.arrives - t, earth.gm, DoubleArray(3) { r[(it + 1) % 3] * v[(it + 2) % 3] - r[(it + 2) % 3] * v[(it + 1) % 3] })).first
		assertTrue(burn.size < 1.1 * apart(straight, v), "straight there it's ${apart(straight, v)}")
		val inside = Trajectory(sol, earth, r, v, t, listOf(burn), 3).arcs.first { it.body === moon }
		assertEquals(high, inside.conic.periapsis, 2e-3 * high)
		// (And trimmed as it comes into its reach.)
		val near = Falling(moon, DoubleArray(3).also { inside.conic.at(inside.from, it, null) }, DoubleArray(3).also { inside.conic.at(inside.from, null, it) }, inside.from)
		val trim = assertNotNull(ways.trim(near, 2.0 * moon.radius))
		assertEquals(2.0 * moon.radius, Trajectory(sol, moon, near.r, near.v, near.t, listOf(trim)).arcs[1].conic.periapsis, 1e-6)
	}

	/** Flown by [Voyage] a leg at a time, each burn a little out in how much and which way: it still gets there. */
	@Test
	fun getsThereFlownBadly() {
		val random = Random(7)
		val voyage = Voyage(sol, { 1.05 * it.radius }, 1e-4)
		for ((round, goal) in listOf(earth to moon, moon to earth, earth to body("Mars"), moon to body("Jupiter"))) {
			var now = low(round, 1.05, 0.37)
			val high = 1.2 * goal.radius
			var arrives: Double? = null
			val told = ArrayList<String>()
			var spent = 0.0
			var there = false
			for (n in 0 until 60) {
				val leg = voyage.next(now, goal, high, arrives, 0.05) ?: throw AssertionError("lost round ${now.body} after $told")
				if (leg.done) { there = true; break }
				arrives = leg.arrives
				val burn = leg.burns.firstOrNull()
				val path = Trajectory(sol, now.body, now.r, now.v, now.t, emptyList(), 1)
				val out = path.arcs[0].takeIf { it.end == Trajectory.End.IN || it.end == Trajectory.End.OUT }
				assertTrue(burn != null || out != null, "nothing to wait for round ${now.body} after $told")
				assertTrue(path.arcs[0].end != Trajectory.End.HIT || burn != null && burn.time < path.arcs[0].to, "into ${now.body} after $told")
				if (burn == null || out != null && out.to < burn.time) {
					val r = DoubleArray(3); val v = DoubleArray(3)
					path.arcs[1].conic.at(out!!.to, r, v)
					told += "to ${path.arcs[1].body}"
					now = Falling(path.arcs[1].body, r, v, out.to)
				} else {
					val at = now.after(burn.time - now.t)
					val poor = burn.copy(prograde = burn.prograde * (1 + 0.004 * random.nextDouble(-1.0, 1.0)), normal = burn.normal + 0.002 * burn.size * random.nextDouble(-1.0, 1.0), radial = burn.radial + 0.002 * burn.size * random.nextDouble(-1.0, 1.0))
					val change = poor.change(at.r, at.v)
					for (k in 0..2) at.v[k] += change[k]
					spent += burn.size
					told += "%.6f round %s at %.2f".format(burn.size / sqrt(earth.gm / 1.04), now.body, length(at.r) / now.body.radius) + Conic(at.r, at.v, now.body.gm, at.t).let { " (%.3f to %.1f)".format(it.periapsis / now.body.radius, it.apoapsis / now.body.radius) }
					now = at
				}
			}
			println("$round to $goal, laps on: %.2f of low orbit's speed, %.0f long: $told".format(spent / sqrt(earth.gm / 1.04), now.t))
			assertTrue(there, "never there")
			assertSame(goal, now.body)
			val conic = Conic(now.r, now.v, goal.gm, now.t)
			assertTrue(abs(conic.periapsis - high) < 0.05 * high && conic.eccentricity < 0.05)
		}
	}

	@Test
	fun meetsShips() {
		for ((high, part, tilt) in listOf(Triple(1.04, 0.31, 0.1), Triple(1.04, 0.9, 0.1), Triple(1.2, 0.5, 0.15), Triple(1.2, 0.62, 0.05), Triple(1.2, 0.1, 0.05), Triple(3.0, 0.1, 0.0))) {
			val from = low(earth, 1.04, 0.3)
			val to = low(earth, high, part, tilt)
			val other = Conic(to.r, to.v, earth.gm, 100.0)
			val stand = 1e-3
			for (fast in listOf(false, true)) {
				// (Run a thousand times as fast as it coasts, all but the last tenth of a time unit; the other's not.)
				val coast = { d: Double -> if (!fast || d < 0.1) d else 0.1 + (d - 0.1) / 1000.0 }
				val route = timed("ship $high $part $tilt $fast", from) { ways.meet(from, Transfers.Mark(other, from.t, from.t, coast = coast), stand, 1.01, 1.0) }
				// (Higher or lower, it's worth waiting till it comes round.)
				if (high != 1.04) assertTrue(route.size / sqrt(earth.gm / 1.04) < if (high < 2.0) 0.15 else 0.5, "$high: ${route.size}")
				val last = flown(from, route).arcs.last()
				val there = from.t + coast(route.burns[0].time - from.t) + coast(route.arrives - route.burns[0].time)
				for (later in listOf(0.0, 0.01)) {
					val r = DoubleArray(3); val v = DoubleArray(3); val r2 = DoubleArray(3); val v2 = DoubleArray(3)
					last.conic.at(route.arrives + later, r, v)
					other.at(there + later, r2, v2)
					assertEquals(stand, apart(r, r2), 2e-5)
					assertTrue(apart(v, v2) < 2e-3, "going ${apart(v, v2)}")
				}
			}
		}
	}

	@Test
	fun knowsWhatsOnTheWay() {
		val mars = body("Mars")
		val phobos = PlayBody("phobos", "Phobos", null, -1, 0.001, 1e-6, null, mars, 0.01)
		assertSame(mars, ways.next(earth, phobos))
		assertSame(phobos, ways.next(mars, phobos))
		assertSame(earth, ways.next(moon, mars))
		assertSame(earth, ways.next(moon, earth))
		assertSame(moon, ways.next(earth, moon))
		assertSame(sol.stars[0], ways.next(earth, sol.stars[0]))
		assertTrue(abs(moon.radius - 0.27) < 0.02)
	}
}
