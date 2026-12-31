package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * Lambert's problem: how to leave one place to be at another a given time later, falling free round a pull. In universal
 * variables (Bate, Mueller & White; Curtis §5.3): the time the way takes rises with z, so z is found by halving, whatever
 * the conic, less than once round.
 */
object Lambert {
	/**
	 * How it goes as it leaves [r1] and as it comes to [r2], [time] seconds later, round a pull of [gm], going round
	 * [north] by the right hand; null if the two are in line with the middle (its plane's any then), or no way's found.
	 */
	fun solve(r1: DoubleArray, r2: DoubleArray, time: Double, gm: Double, north: DoubleArray): Pair<DoubleArray, DoubleArray>? {
		if (!(time > 0.0) || gm <= 0.0) return null
		val a = sqrt(dot(r1, r1))
		val b = sqrt(dot(r2, r2))
		val turn = dot(r1, r2) / (a * b)
		val side = (r1[1] * r2[2] - r1[2] * r2[1]) * north[0] + (r1[2] * r2[0] - r1[0] * r2[2]) * north[1] + (r1[0] * r2[1] - r1[1] * r2[0]) * north[2]
		// (A: the sine of half the turn's part in it, negative the long way round.)
		val shape = sqrt(a * b * (1.0 + turn).coerceAtLeast(0.0)) * if (side >= 0.0) 1.0 else -1.0
		if (abs(shape) < 1e-7 * sqrt(a * b) || 1.0 - turn < 1e-14) return null
		fun y(z: Double) = a + b + shape * (z * s(z) - 1.0) / sqrt(c(z))
		// (The time it takes, or NaN where there's no such way.)
		fun takes(z: Double): Double {
			val y = y(z)
			if (y < 0.0) return Double.NaN
			val x = sqrt(y / c(z))
			return (x * x * x * s(z) + shape * sqrt(y)) / sqrt(gm)
		}
		var lo = -4.0
		var hi = ROUND
		// (Low enough that it's sooner; no way at all counts as too soon, as y falls below nought there.)
		while (takes(lo).let { !it.isNaN() && it > time }) { lo *= 2.0; if (lo < -1e5) return null }
		repeat(200) {
			val mid = 0.5 * (lo + hi)
			val t = takes(mid)
			if (t.isNaN() || t <= time) lo = mid else hi = mid
		}
		val z = 0.5 * (lo + hi)
		val y = y(z)
		if (!(y > 0.0) || abs(takes(z) - time) > 1e-6 * time) return null
		val f = 1.0 - y / a
		val g = shape * sqrt(y / gm)
		val gDot = 1.0 - y / b
		return DoubleArray(3) { (r2[it] - f * r1[it]) / g } to DoubleArray(3) { (gDot * r2[it] - r1[it]) / g }
	}

	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

	/** Once round: z there (4π²), just short of it. */
	private const val ROUND = 39.4784176043574 * (1.0 - 1e-9)

	/** Stumpff's C and S (Conic's). */
	private fun c(z: Double): Double = when {
		z > 1e-6 -> (1.0 - cos(sqrt(z))) / z
		z < -1e-6 -> (cosh(sqrt(-z)) - 1.0) / -z
		else -> 0.5 - z / 24.0
	}

	private fun s(z: Double): Double = when {
		z > 1e-6 -> sqrt(z).let { (it - sin(it)) / (it * it * it) }
		z < -1e-6 -> sqrt(-z).let { (sinh(it) - it) / (it * it * it) }
		else -> 1.0 / 6.0 - z / 120.0
	}
}
