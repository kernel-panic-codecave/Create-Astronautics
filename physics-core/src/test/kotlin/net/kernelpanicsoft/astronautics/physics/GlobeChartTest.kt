package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A planet's map charted round a viewer (GlobeChart): right-handed (so the boundary's map is a turn, not a mirror), east
 * the way u grows and north the way v falls, and carried alike however finely its path's sampled (so the client's chart
 * from its camera and the server's from the entity agree).
 */
class GlobeChartTest {
	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

	/** How far apart two places on the map are, round it (each way wrapping). */
	private fun apart(a: Double, b: Double): Double = abs(((a - b) % 1.0 + 1.5) % 1.0 - 0.5)

	/** The way out at latitude [phi] and longitude [lambda] (planet frame: y north, longitude atan2(z, x)). */
	private fun at(phi: Double, lambda: Double) = doubleArrayOf(cos(phi) * cos(lambda), sin(phi), cos(phi) * sin(lambda))

	private fun assertRightHanded(chart: GlobeChart, why: String) {
		val en = cross(chart.e, chart.n)
		for (k in 0..2) assertEquals(chart.s[k], en[k], 1e-9, "$why: e × n isn't s")
		assertEquals(0.0, dot(chart.e, chart.s), 1e-9, "$why: e isn't across s")
		assertEquals(1.0, sqrt(dot(chart.e, chart.e)), 1e-9, "$why: e isn't a unit")
	}

	@Test
	fun eastAndNorth() {
		val chart = GlobeChart()
		chart.follow(at(0.3, 1.0), 0.0)
		assertRightHanded(chart, "started")
		// (North at the north pole's side: n leans toward +y.)
		assertTrue(chart.n[1] > 0.0, "north points away from the north pole: ${chart.n.toList()}")
		val u0 = chart.u; val v0 = chart.v
		// (A little east: longitude falls.)
		chart.follow(at(0.3, 0.99), 0.0)
		assertTrue(apart(chart.u, u0) > 0.0 && ((chart.u - u0 + 1.5) % 1.0 - 0.5) > 0.0, "east didn't raise u: $u0 to ${chart.u}")
		assertEquals(v0, chart.v, 1e-4, "east moved v")
		val u1 = chart.u; val v1 = chart.v
		// (A little north: v falls.)
		chart.follow(at(0.31, 0.99), 0.0)
		assertTrue(((chart.v - v1 + 1.5) % 1.0 - 0.5) < 0.0, "north didn't lower v: $v1 to ${chart.v}")
		assertEquals(u1, chart.u, 1e-4, "north moved u")
		assertRightHanded(chart, "carried")
	}

	@Test
	fun startsAlikeEitherWay() {
		for ((u, v) in listOf(0.1 to 0.3, 0.75 to 0.5, 0.5 to 0.9, 0.0 to 0.02)) {
			val placed = GlobeChart().also { it.startAt(u, v) }
			val way = DoubleArray(3).also { GlobeChart.wayAt(u, v, 0.0, it) }
			val followed = GlobeChart().also { it.follow(way, 0.0) }
			assertEquals(0.0, apart(placed.u, followed.u), 1e-9, "u at ($u, $v)")
			assertEquals(0.0, apart(placed.v, followed.v), 1e-9, "v at ($u, $v)")
			for (k in 0..2) {
				assertEquals(placed.s[k], followed.s[k], 1e-9, "s at ($u, $v)")
				assertEquals(placed.e[k], followed.e[k], 1e-9, "e at ($u, $v)")
			}
			assertRightHanded(placed, "placed at ($u, $v)")
		}
	}

	/**
	 * A winding path over the poles, sampled every frame or every tick (each step under a [GlobeChart.JUMP]: a flight's):
	 * the same chart at its end.
	 */
	@Test
	fun theSameHoweverFine() {
		fun path(t: Double): DoubleArray = at(1.4 * sin(2.3 * t), 3.0 * t + 0.8 * sin(5.0 * t))
		fun run(steps: Int): GlobeChart {
			val chart = GlobeChart()
			for (i in 0..steps) chart.follow(path(i.toDouble() / steps), 0.1 * i / steps)
			return chart
		}
		val coarse = run(20000)
		val fine = run(100000)
		println("Charted coarse (${coarse.u}, ${coarse.v}), fine (${fine.u}, ${fine.v})")
		assertEquals(0.0, apart(coarse.u, fine.u), 2e-3, "u")
		assertEquals(0.0, apart(coarse.v, fine.v), 2e-3, "v")
		for (k in 0..2) assertEquals(fine.e[k], coarse.e[k], 1e-2, "e")
		assertRightHanded(coarse, "coarse")
		assertRightHanded(fine, "fine")
	}

	/** After a jump (a teleport), a chart's started afresh at the true place: carried or not before, it's the same. */
	@Test
	fun startsAfreshAfterAJump() {
		val carried = GlobeChart()
		for (i in 0..2000) carried.follow(at(1.2 * sin(i / 300.0), i / 400.0), 0.0)
		carried.follow(at(-0.4, 2.5), 0.0)
		val fresh = GlobeChart().also { it.follow(at(-0.4, 2.5), 0.0) }
		assertEquals(0.0, apart(carried.u, fresh.u), 1e-9, "u")
		assertEquals(0.0, apart(carried.v, fresh.v), 1e-9, "v")
		for (k in 0..2) assertEquals(fresh.e[k], carried.e[k], 1e-9, "e")
	}

	/** The planet turns east: a place on it, seen along the level's axes, moves the way longitude falls. */
	@Test
	fun turnsEast() {
		val then = DoubleArray(3).also { GlobeChart.wayAt(0.25, 0.5, 0.0, it) }
		val now = DoubleArray(3).also { GlobeChart.wayAt(0.25, 0.5, 0.1, it) }
		val lambdaThen = atan2(then[2], then[0])
		val lambdaNow = atan2(now[2], now[0])
		assertEquals(-0.1, ((lambdaNow - lambdaThen + 3 * PI) % (2 * PI)) - PI, 1e-9)
	}
}
