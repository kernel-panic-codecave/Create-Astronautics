package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.sqrt

/**
 * How far light passing a Schwarzschild hole of mass M is bent, exactly: impact parameter b, from far off to far off,
 * α(b) = 2 ∫₀^u₀ du / √(1/b² − u² + 2Mu³) − π (u = 1/r; u₀ where it turns, the least positive root). It runs from
 * 4M/b far out to −ln(b/b_c − 1) − 0.40 by the photon sphere's shadow edge, b_c = 3√3 M, inside which light's taken.
 */
object SchwarzschildDeflection {
	/** The shadow's edge, b_c / M. */
	val EDGE: Double = 3.0 * sqrt(3.0)

	/** The bend (radians) at impact parameter [b] (in M; more than [EDGE]). */
	fun alpha(b: Double): Double {
		require(b > EDGE) { "b ($b) must be outside the shadow ($EDGE)" }
		val inverse = 1.0 / (b * b)
		fun f(u: Double) = inverse - u * u + 2.0 * u * u * u
		// (Where it turns: f falls from 1/b² at u = 0 to its least at u = 1/3, the photon sphere, below 0 for b > b_c.)
		var lo = 0.0
		var hi = 1.0 / 3.0
		repeat(200) {
			val mid = 0.5 * (lo + hi)
			if (f(mid) > 0.0) lo = mid else hi = mid
		}
		val u0 = lo
		// (u = u₀(1 − v²): f vanishes as v² at the turn, the integrand stays finite.)
		val sweep = gauss { v ->
			val u = u0 * (1.0 - v * v)
			val fu = f(u)
			if (fu <= 0.0) 0.0 else 2.0 * u0 * v / sqrt(fu)
		}
		return 2.0 * sweep - PI
	}

	/** Composite Gauss–Legendre (5 points, 400 pieces) over 0..1. */
	private fun gauss(f: (Double) -> Double): Double {
		val pieces = 400
		val nodes = doubleArrayOf(-0.9061798459386640, -0.5384693101056831, 0.0, 0.5384693101056831, 0.9061798459386640)
		val weights = doubleArrayOf(0.2369268850561891, 0.4786286704993665, 0.5688888888888889, 0.4786286704993665, 0.2369268850561891)
		val h = 1.0 / pieces
		var sum = 0.0
		for (k in 0 until pieces) {
			val mid = (k + 0.5) * h
			for (j in nodes.indices) sum += weights[j] * f(mid + 0.5 * h * nodes[j])
		}
		return 0.5 * h * sum
	}
}
