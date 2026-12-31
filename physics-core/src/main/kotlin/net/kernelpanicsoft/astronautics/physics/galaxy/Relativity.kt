package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Special relativity as an impulse engine has it (docs/space.md: the impulse engine): what a speed costs, how slow a ship's own time
 * goes at it, and how the sky looks from it. Speeds are shares of light's.
 */
object Relativity {
	/** As near light's speed as anything's taken to go: past it, what's worked out from it is lost to rounding. */
	const val NEAREST = 1.0 - 1e-9

	/** How many times slower time goes at [beta], and how many times shorter lengths are along the way. */
	fun gamma(beta: Double): Double = 1.0 / sqrt((1.0 - beta) * (1.0 + beta))

	/** What going at [beta] takes, in the ship's own rest energies (γ − 1; no rounding away when slow). */
	fun energy(beta: Double): Double = gamma(beta).let { it * it * beta * beta / (it + 1.0) }

	/** How fast [energy] rest energies have a ship going: [energy]'s other way round. */
	fun speed(energy: Double): Double = max(energy, 0.0).let { min(sqrt(it * (it + 2.0)) / (it + 1.0)) }

	private fun min(beta: Double) = if (beta < NEAREST) beta else NEAREST

	/** Its speed [v] (along any axes) once it is pushed along [way] (a unit vector) by [by] (momentum over rest mass and light's speed): never to light's. */
	fun pushed(v: DoubleArray, way: DoubleArray, by: Double): DoubleArray {
		// (Momentum over rest mass: γβ. The push adds to it.)
		val g = gamma(length(v).coerceAtMost(NEAREST))
		val p = DoubleArray(3) { v[it] * g + way[it] * by }
		val much = length(p)
		val k = if (much > 0.0) min(much / sqrt(1.0 + much * much)) / much else 0.0
		return DoubleArray(3) { p[it] * k }
	}

	/**
	 * Which way light from [from] (a unit vector to what it's from, as one at rest sees it) is seen to come aboard a ship going at [v]:
	 * nearer to dead ahead. Into [out].
	 */
	fun seen(from: DoubleArray, v: DoubleArray, out: DoubleArray): DoubleArray {
		val g = gamma(length(v))
		val along = from[0] * v[0] + from[1] * v[1] + from[2] * v[2]
		val k = 1.0 + g / (g + 1.0) * along
		val d = 1.0 / (g * (1.0 + along))
		for (i in 0..2) out[i] = d * (from[i] + g * k * v[i])
		return out
	}

	/** How many times higher that light's frequency is seen ([from] as one at rest sees it): bluer ahead, redder behind. A star's as hot by it as it's times as hot. */
	fun shift(from: DoubleArray, v: DoubleArray): Double = gamma(length(v)) * (1.0 + from[0] * v[0] + from[1] * v[1] + from[2] * v[2])

	private fun length(a: DoubleArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
}
