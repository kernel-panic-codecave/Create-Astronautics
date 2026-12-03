package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayOrbit
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Free falls in closed form (Conic): the same as Kepler's ellipses, as integrating the pull on any conic, either way in time. */
class ConicTest {
	private fun dist(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))

	@Test
	fun ellipsesAreKeplers() {
		// (Far out, at the play scale: a ship a million blocks from a sun, on an eccentric, tilted orbit.)
		val orbit = PlayOrbit(1.0e6, 0.4, 0.3, 1.1, 2.0, 0.5, 3.84e10)
		val r0 = DoubleArray(3)
		val v0 = DoubleArray(3)
		orbit.position(100.0, r0)
		orbit.velocity(100.0, v0)
		val conic = Conic(r0, v0, orbit.gm, 100.0)
		assertEquals(orbit.period, conic.period, 1e-9 * orbit.period)
		val want = DoubleArray(3)
		val wantV = DoubleArray(3)
		val got = DoubleArray(3)
		val gotV = DoubleArray(3)
		for (t in listOf(100.0, 101.0, 2000.0, -5000.0, 0.37 * orbit.period, 12.6 * orbit.period, -3.3 * orbit.period)) {
			orbit.position(t, want)
			orbit.velocity(t, wantV)
			conic.at(t, got, gotV)
			// (To a hundredth of a block a million out, many laps on.)
			assertTrue(dist(want, got) < 1e-2, "at $t: ${got.toList()} not ${want.toList()}")
			assertTrue(dist(wantV, gotV) < 1e-6 * sqrt(wantV[0] * wantV[0] + wantV[1] * wantV[1] + wantV[2] * wantV[2]), "velocity at $t")
		}
	}

	@Test
	fun anyConicIsTheFall() {
		// Bound, nearly parabolic and unbound, either way in time: against the pull integrated finely (RK4).
		val gm = 3.84e10
		for (speed in listOf(150.0, 277.0, 277.128, 400.0, 1200.0)) {
			val r0 = doubleArrayOf(1.0e6, 2.0e4, -3.0e4)
			val v0 = doubleArrayOf(-20.0, 5.0, speed)
			val conic = Conic(r0, v0, gm, 0.0)
			for (span in listOf(3000.0, -3000.0)) {
				val x = r0.copyOf()
				val v = v0.copyOf()
				val steps = 30000
				val h = span / steps
				fun acc(p: DoubleArray): DoubleArray {
					val d = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
					return DoubleArray(3) { -gm * p[it] / (d * d * d) }
				}
				repeat(steps) {
					val a1 = acc(x)
					val x2 = DoubleArray(3) { x[it] + 0.5 * h * v[it] }
					val v2 = DoubleArray(3) { v[it] + 0.5 * h * a1[it] }
					val a2 = acc(x2)
					val x3 = DoubleArray(3) { x[it] + 0.5 * h * v2[it] }
					val v3 = DoubleArray(3) { v[it] + 0.5 * h * a2[it] }
					val a3 = acc(x3)
					val x4 = DoubleArray(3) { x[it] + h * v3[it] }
					val v4 = DoubleArray(3) { v[it] + h * a3[it] }
					val a4 = acc(x4)
					for (k in 0..2) {
						x[k] += h / 6.0 * (v[k] + 2.0 * v2[k] + 2.0 * v3[k] + v4[k])
						v[k] += h / 6.0 * (a1[k] + 2.0 * a2[k] + 2.0 * a3[k] + a4[k])
					}
				}
				val got = DoubleArray(3)
				val gotV = DoubleArray(3)
				conic.at(span, got, gotV)
				assertTrue(dist(x, got) < 1e-3, "at $speed blocks/s, $span s: ${got.toList()} not ${x.toList()} (α ${conic.alpha})")
				assertTrue(dist(v, gotV) < 1e-6, "velocity at $speed blocks/s, $span s")
			}
		}
	}

	@Test
	fun nothingPullingIsAStraightLine() {
		val conic = Conic(doubleArrayOf(1.0e6, 0.0, 5.0), doubleArrayOf(-20.0, 1.0, 0.0), 0.0, 10.0)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		conic.at(60.0, r, v)
		assertEquals(1.0e6 - 1000.0, r[0], 1e-9)
		assertEquals(50.0, r[1], 1e-9)
		assertEquals(-20.0, v[0], 0.0)
		// (Re-anchored: the same line.)
		conic.rebased(30.0).at(60.0, r, null)
		assertEquals(1.0e6 - 1000.0, r[0], 1e-9)
	}
}
