package net.kernelpanicsoft.astronautics.physics.wormhole

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A free fall through [throat] (ds² = dl² + r(l)² dΩ²): at time [epoch] (s) at [l0] along it (toward B positive) in
 * direction [n0] round it (unit), moving at [v0] (a second; its part along [n0] is along the throat, the rest round it).
 * Its geodesic stays in one plane: h = r² φ' is kept, l'' = h² r'(l) / r³. Followed by steps (RK4) from [epoch], each no
 * more than a tenth of the throat's radius long, and carried on from where it was last asked for; past either mouth its
 * flare's run on.
 */
class ThroatFall(val throat: Throat, val l0: Double, n0: DoubleArray, v0: DoubleArray, val epoch: Double) {
	private val n0 = n0.copyOf()
	private val v0 = v0.copyOf()
	private val along0 = dot(v0, n0)
	private val across0 = DoubleArray(3) { v0[it] - n0[it] * along0 }
	private val round0 = sqrt(dot(across0, across0))

	/** The way round it goes (unit, square to [n0]): any, if it goes none. */
	private val t0: DoubleArray = if (round0 > 1e-12) DoubleArray(3) { across0[it] / round0 } else square(this.n0)

	private val h = throat.r(l0) * round0
	private val speed = sqrt(dot(v0, v0))
	private val step = minOf(0.05, if (speed > 0.0) 0.1 * throat.radius / speed else 0.05)

	private var t = 0.0
	private var l = l0
	private var along = along0
	private var phi = 0.0

	/** At some time: how far along ([l]), which way round ([n], unit), how it moves ([v]), and the turn round the throat since the start, [angle] about [axis]. */
	class At(val l: Double, val n: DoubleArray, val v: DoubleArray, val axis: DoubleArray, val angle: Double)

	@Synchronized
	fun at(time: Double): At {
		val to = time - epoch
		// (Back before where it was last asked for: from the start again; before that, back from there.)
		if (to < t) {
			t = 0.0
			l = l0
			along = along0
			phi = 0.0
		}
		if (to < 0.0) return give(l0 + along0 * to, along0, h / (throat.r(l0) * throat.r(l0)) * to)
		// (A long way ahead (the clock jumped): coarser, not for ever.)
		val each = maxOf(step, (to - t) / MOST_STEPS)
		while (to - t > each) {
			advance(each)
			t += each
		}
		val kept = doubleArrayOf(l, along, phi)
		advance(to - t)
		val now = give(l, along, phi)
		l = kept[0]
		along = kept[1]
		phi = kept[2]
		return now
	}

	private fun give(l: Double, along: Double, phi: Double): At {
		val c = cos(phi)
		val s = sin(phi)
		val round = h / throat.r(l)
		return At(l, DoubleArray(3) { n0[it] * c + t0[it] * s }, DoubleArray(3) { (n0[it] * c + t0[it] * s) * along + (t0[it] * c - n0[it] * s) * round },
			cross(n0, t0), phi)
	}

	private fun pull(l: Double): Double {
		val r = throat.r(l)
		val s = abs(l) - throat.length / 2.0
		// (r' = s / r on the flares, none in the tunnel.)
		return if (s <= 0.0) 0.0 else h * h * (if (l < 0.0) -s else s) / (r * r * r * r)
	}

	private fun turning(l: Double): Double = throat.r(l).let { h / (it * it) }

	private fun advance(dt: Double) {
		val a1 = pull(l)
		val v2 = along + 0.5 * dt * a1
		val l2 = l + 0.5 * dt * along
		val a2 = pull(l2)
		val v3 = along + 0.5 * dt * a2
		val l3 = l + 0.5 * dt * v2
		val a3 = pull(l3)
		val v4 = along + dt * a3
		val l4 = l + dt * v3
		phi += dt / 6.0 * (turning(l) + 2.0 * turning(l2) + 2.0 * turning(l3) + turning(l4))
		l += dt / 6.0 * (along + 2.0 * v2 + 2.0 * v3 + v4)
		along += dt / 6.0 * (a1 + 2.0 * a2 + 2.0 * a3 + pull(l4))
	}

	companion object {
		private const val MOST_STEPS = 20_000

		private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

		private fun cross(a: DoubleArray, b: DoubleArray) =
			doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

		private fun square(n: DoubleArray): DoubleArray {
			val c = cross(n, if (abs(n[1]) < 0.9) doubleArrayOf(0.0, 1.0, 0.0) else doubleArrayOf(1.0, 0.0, 0.0))
			val size = sqrt(dot(c, c))
			return DoubleArray(3) { c[it] / size }
		}
	}
}
