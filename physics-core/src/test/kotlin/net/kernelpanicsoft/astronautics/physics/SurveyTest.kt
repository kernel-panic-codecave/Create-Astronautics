package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a satellite's orbit has passed over (Survey), round a planet as big as Earth is here. */
class SurveyTest {
	private val radius = 8.0e6 / (2 * PI)
	private val gm = 1000.0 * 1000.0 * radius
	private val day = 9 * 3600.0
	private fun spin(t: Double) = 2 * PI * t / day

	/** A round orbit [high] up, leaning [lean] from the equator. */
	private fun orbit(high: Double, lean: Double): Conic {
		val r = radius + high
		val v = sqrt(gm / r)
		return Conic(doubleArrayOf(r, 0.0, 0.0), doubleArrayOf(0.0, v * sin(lean), -v * cos(lean)), gm, 0.0)
	}

	/** How finely the ground's seen that's [out] in the planet's own frame. */
	private fun Survey.at(out: DoubleArray): Int? {
		val far = sqrt(out.sumOf { it * it })
		val on = DoubleArray(2)
		GuyouMap(1.0).toGround(-out[0] / far, out[2] / far, out[1] / far, on)
		return level(on[0] / 2 + 0.5, on[1] + 0.5)
	}

	/** Past every edge a cell's neighbour is what's there on the globe. */
	@Test
	fun edgesMeet() {
		val map = GuyouMap(1.0)
		val out = DoubleArray(3); val past = DoubleArray(3)
		for ((i, j) in listOf(-1 to 100, Survey.WIDE to 400, 100 to -1, 700 to -1, 100 to Survey.HIGH, 900 to Survey.HIGH)) {
			val at = Survey.beside(i, j)
			map.toGlobe((i + 0.5) / Survey.WIDE * 2 - 1, (j + 0.5) / Survey.HIGH - 0.5, past)
			map.toGlobe((at % Survey.WIDE + 0.5) / Survey.WIDE * 2 - 1, (at / Survey.WIDE + 0.5) / Survey.HIGH - 0.5, out)
			for (k in 0..2) assertEquals(past[k], out[k], 1e-9, "past the edge at $i, $j")
		}
	}

	/** A quarter lap's strip is under where it's been, as wide as it's high, and nowhere else; the same again's no news. */
	@Test
	fun asWideAsHigh() {
		val high = 200_000.0
		val orbit = orbit(high, 1.1)
		val seen = Survey()
		val quarter = orbit.period / 4
		assertTrue(seen.sweep(orbit, radius, 1.0, 0.0, quarter, ::spin))
		assertFalse(seen.sweep(orbit, radius, 1.0, 0.0, quarter, ::spin))
		val r = DoubleArray(3); val v = DoubleArray(3)
		for (n in 1..9) {
			val t = quarter * n / 10
			orbit.at(t, r, v)
			val l = sqrt(r.sumOf { it * it })
			// (To the side of its way over the ground, that turned under it.)
			val turn = 2 * PI / day
			val way = doubleArrayOf(v[0] - turn * r[2], v[1], v[2] + turn * r[0])
			val side = doubleArrayOf(r[1] * way[2] - r[2] * way[1], r[2] * way[0] - r[0] * way[2], r[0] * way[1] - r[1] * way[0]).also { s -> val m = sqrt(s.sumOf { it * it }); for (k in 0..2) s[k] /= m }
			for ((off, there) in listOf(0.0 to true, 0.42 to true, -0.42 to true, 0.6 to false, -0.6 to false)) {
				val a = off * high / radius
				val out = GlobeChart.toPlanet(DoubleArray(3) { r[it] / l * cos(a) + side[it] * sin(a) }, spin(t))
				assertEquals(if (there) Survey.finest(high) else null, seen.at(out), "$off of its height to the side at $n tenths")
			}
		}
	}

	/** Over the poles it sees all of it in time; round the equator only a band; and nearer, finer. */
	@Test
	fun polesSeeAll() {
		val far = Survey()
		val polar = orbit(500_000.0, PI / 2)
		var laps = 0
		while (far.share() < 0.999 && laps < 40) { far.sweep(polar, radius, 1.0, laps * polar.period, (laps + 1) * polar.period, ::spin); laps++ }
		println("Survey: all of it from 500 km over the poles in $laps laps, ${"%.1f".format(laps * polar.period / 3600)} h")
		assertTrue(laps in 5..25, "$laps laps")

		val band = Survey()
		val low = orbit(52_000.0, 0.0)
		for (lap in 0 until 5) band.sweep(low, radius, 1.0, lap * low.period, (lap + 1) * low.period, ::spin)
		// (A zone's share of a globe is the sine of how far it goes from the equator.)
		assertEquals(sin(26_000.0 / radius), band.share(), 0.006)

		assertTrue(far.merge(band))
		assertEquals(6, far.at(doubleArrayOf(0.0, 0.0, 1.0)))
		assertEquals(9, far.at(doubleArrayOf(0.0, 1.0, 0.0)))
	}
}
