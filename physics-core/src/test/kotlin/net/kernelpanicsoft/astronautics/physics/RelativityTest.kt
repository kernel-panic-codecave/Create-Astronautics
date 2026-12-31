package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Relativity
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelativityTest {
	/** What the design has speeds cost, and back. */
	@Test
	fun speedCostsMoreNearLight() {
		for ((beta, cost) in listOf(0.8 to 0.667, 0.9 to 1.294, 0.95 to 2.203, 0.99 to 6.089)) {
			assertEquals(cost, Relativity.energy(beta), 0.001)
			assertEquals(beta, Relativity.speed(Relativity.energy(beta)), 1e-12)
		}
		// (Slow, it's half the square of the speed, as ever.)
		assertEquals(0.5e-10, Relativity.energy(1e-5), 1e-19)
		assertTrue(Relativity.speed(1e30) < 1.0)
	}

	/** Pushed on and on it nears light's speed, never gets there; pushed back as much, it stops. */
	@Test
	fun pushesNeverReachLight() {
		val on = doubleArrayOf(0.6, 0.0, 0.8); val back = doubleArrayOf(-0.6, 0.0, -0.8)
		var v = DoubleArray(3)
		repeat(100) { v = Relativity.pushed(v, on, 0.1) }
		val speed = sqrt(v.sumOf { it * it })
		assertEquals(10.0 / sqrt(101.0), speed, 1e-9)
		repeat(100) { v = Relativity.pushed(v, back, 0.1) }
		assertTrue(v.all { abs(it) < 1e-9 })
	}

	/** Seen from a moving ship: ways stay unit vectors, crowd ahead, and shift as they should; dead ahead and behind by √((1+β)/(1−β)). */
	@Test
	fun skyCrowdsAhead() {
		val v = doubleArrayOf(0.0, 0.0, 0.8); val out = DoubleArray(3)
		Relativity.seen(doubleArrayOf(1.0, 0.0, 0.0), v, out)
		assertEquals(0.8, out[2], 1e-12)
		assertEquals(1.0, out.sumOf { it * it }, 1e-12)
		Relativity.seen(doubleArrayOf(0.0, 0.6, -0.8), v, out)
		assertEquals(1.0, out.sumOf { it * it }, 1e-12)
		assertEquals(3.0, Relativity.shift(doubleArrayOf(0.0, 0.0, 1.0), v), 1e-12)
		assertEquals(1.0 / 3.0, Relativity.shift(doubleArrayOf(0.0, 0.0, -1.0), v), 1e-12)
		// (Turned round, a ship coming the other way sees what was there.)
		val back = Relativity.seen(out, doubleArrayOf(0.0, 0.0, -0.8), DoubleArray(3))
		assertEquals(0.6, back[1], 1e-12); assertEquals(-0.8, back[2], 1e-12)
	}
}
