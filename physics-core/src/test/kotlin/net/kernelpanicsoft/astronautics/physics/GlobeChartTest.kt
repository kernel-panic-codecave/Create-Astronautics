package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.test.Test
import kotlin.test.assertEquals

/** The place on a planet's ground under a viewer (GlobeChart); that it's the ground's there, whichever way it came, is GuyouMapTest's. */
class GlobeChartTest {
	/** The ground's middle is half way round its equator: out there −x, east +z, north up. */
	@Test
	fun theMiddle() {
		val chart = GlobeChart(GuyouMap(1000.0)).also { it.follow(doubleArrayOf(-5.0, 0.0, 0.0), 0.0) }
		assertEquals(0.5, chart.u, 1e-9)
		assertEquals(0.5, chart.v, 1e-9)
		for ((axis, way) in listOf(chart.s to listOf(-1.0, 0.0, 0.0), chart.e to listOf(0.0, 0.0, 1.0), chart.n to listOf(0.0, 1.0, 0.0)))
			for (k in 0..2) assertEquals(way[k], axis[k], 1e-9)
	}

	/** Past the ground's north edge it's back in over it, turned half round about a corner (0.3 of the way across meets 0.2): the same place on the globe, its axes the other way. */
	@Test
	fun pastTheEdge() {
		val past = GlobeChart(GuyouMap(1000.0)).also { it.startAt(0.3, -0.1) }
		val home = GlobeChart(GuyouMap(1000.0)).also { it.startAt(0.2, 0.1) }
		assertEquals(home.u, past.u, 1e-9)
		assertEquals(home.v, past.v, 1e-9)
		for (k in 0..2) {
			assertEquals(home.s[k], past.s[k], 1e-9)
			assertEquals(-home.e[k], past.e[k], 1e-6)
			assertEquals(-home.n[k], past.n[k], 1e-6)
		}
	}

	/** The planet turns east: a place on it, seen along the level's axes, moves the way longitude falls; and back in its own frame it's where it was. */
	@Test
	fun turnsEast() {
		val place = doubleArrayOf(0.6, 0.0, -0.8)
		val now = DoubleArray(3).also { GlobeChart.toLevel(place, 0.1, it) }
		assertEquals(-0.1, (atan2(now[2], now[0]) - atan2(place[2], place[0]) + 3 * PI) % (2 * PI) - PI, 1e-9)
		val back = GlobeChart.toPlanet(now, 0.1)
		for (k in 0..2) assertEquals(place[k], back[k], 1e-12)
	}
}
