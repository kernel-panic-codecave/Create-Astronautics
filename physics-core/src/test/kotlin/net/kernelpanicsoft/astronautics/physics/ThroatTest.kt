package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThroatTest {
	/** Zero length, a far mouth: Ellis's wormhole. */
	private val ellis = Throat(radius = 1.0, length = 0.0, mouth = 1e4)

	@Test
	fun `zero length and a far mouth sweep light through as Ellis's wormhole does`() {
		for (h in listOf(0.1, 0.5, 0.9)) {
			val exit = ellis.pass(h)
			assertEquals(1, exit.side, "h $h gets through")
			// (Ellis's 2(h/b₀)K(h/b₀) runs to infinity; the mouth's at 10⁴: less the tail past it, about 2h/R.)
			val expected = 2.0 * h * Throat.ellipticK(h) - 2.0 * h / ellis.mouth
			assertClose(expected, exit.sweep, 1e-4, "through sweep at h $h")
		}
	}

	@Test
	fun `light turning back is bent as round Ellis's wormhole`() {
		for (h in listOf(1.5, 3.0, 10.0)) {
			val exit = ellis.pass(h)
			assertEquals(-1, exit.side, "h $h turns back")
			// (Bent: its sweep beyond a straight line's through the mouth's sphere, 2 arccos(h/R).)
			val bending = exit.sweep - 2.0 * acos(h / ellis.mouth)
			assertClose(2.0 * Throat.ellipticK(1.0 / h) - PI, bending, 2e-3, "bending at h $h")
		}
	}

	@Test
	fun `straight in goes straight through, without sweeping`() {
		val throat = Throat(radius = 2.0, length = 30.0, mouth = 5.0)
		val exit = throat.pass(0.0)
		assertEquals(1, exit.side)
		assertEquals(0.0, exit.sweep, 1e-12)
	}

	@Test
	fun `the tunnel adds its length's sweep`() {
		val short = Throat(radius = 1.0, length = 0.0, mouth = 3.0)
		val long = Throat(radius = 1.0, length = 20.0, mouth = 3.0)
		for (h in listOf(0.2, 0.7)) {
			val extra = long.pass(h).sweep - short.pass(h).sweep
			assertClose(20.0 * h / sqrt(1.0 - h * h), extra, 1e-9, "tunnel sweep at h $h")
		}
	}

	@Test
	fun `traced light matches the light path integrated directly`() {
		val throat = Throat(radius = 1.5, length = 12.0, mouth = 4.0)
		val starts = listOf(
			Triple(-throat.halfLength, 0.6, 1), Triple(-throat.halfLength, 1.4, 1), Triple(-throat.halfLength, 2.5, 1),
			Triple(0.0, 1.2, 1), Triple(3.0, 0.9, -1), Triple(throat.halfLength - 0.5, 1.8, -1), Triple(-9.0, 1.0, -1),
		)
		for ((l, h, heading) in starts) {
			val traced = throat.trace(l, h, heading)
			val (side, sweep) = integrate(throat, l, h, heading)
			assertEquals(side, traced.side, "side from l $l, h $h, heading $heading")
			assertClose(sweep, traced.sweep, 2e-4, "sweep from l $l, h $h, heading $heading")
		}
	}

	@Test
	fun `light near the throat's radius winds round it without limit`() {
		val throat = Throat(radius = 1.0, length = 0.0, mouth = 5.0)
		assertTrue(throat.pass(1.0 - 1e-7).sweep > 10.0, "just inside: ${throat.pass(1.0 - 1e-7).sweep}")
		assertTrue(throat.pass(1.0 + 1e-7).sweep > 10.0, "just outside: ${throat.pass(1.0 + 1e-7).sweep}")
	}

	/**
	 * The light path from [l0] with impact parameter [h], heading along l by [heading], integrated (RK4 on
	 * l'' = h² r' / r³, ψ' = h / r²) to a mouth: its side and sweep.
	 */
	private fun integrate(throat: Throat, l0: Double, h: Double, heading: Int): Pair<Int, Double> {
		fun dr(l: Double): Double {
			val s = abs(l) - throat.length / 2.0
			return if (s <= 0.0) 0.0 else sign(l) * s / throat.r(l)
		}
		fun accel(l: Double): Double { val r = throat.r(l); return h * h * dr(l) / (r * r * r) }
		var l = l0
		var v = heading * sqrt((1.0 - h * h / (throat.r(l0) * throat.r(l0))).coerceAtLeast(0.0))
		var psi = 0.0
		val step = 1e-3
		var steps = 0
		// (Starting at a mouth heading out isn't asked; nudged in from one, a path is followed until it's back out.)
		while (steps < 20_000_000) {
			val k1l = v; val k1v = accel(l); val k1p = h / (throat.r(l) * throat.r(l))
			val l2 = l + 0.5 * step * k1l; val k2l = v + 0.5 * step * k1v; val k2v = accel(l2); val k2p = h / (throat.r(l2) * throat.r(l2))
			val l3 = l + 0.5 * step * k2l; val k3l = v + 0.5 * step * k2v; val k3v = accel(l3); val k3p = h / (throat.r(l3) * throat.r(l3))
			val l4 = l + step * k3l; val k4l = v + step * k3v; val k4v = accel(l4); val k4p = h / (throat.r(l4) * throat.r(l4))
			val nl = l + step / 6.0 * (k1l + 2 * k2l + 2 * k3l + k4l)
			val nv = v + step / 6.0 * (k1v + 2 * k2v + 2 * k3v + k4v)
			val np = psi + step / 6.0 * (k1p + 2 * k2p + 2 * k3p + k4p)
			if (abs(nl) >= throat.halfLength) {
				// (The last bit to the mouth, linearly.)
				val f = (throat.halfLength - abs(l)) / (abs(nl) - abs(l))
				return sign(nl).toInt() to psi + f * (np - psi)
			}
			l = nl; v = nv; psi = np
			steps++
		}
		error("light didn't leave")
	}
}
