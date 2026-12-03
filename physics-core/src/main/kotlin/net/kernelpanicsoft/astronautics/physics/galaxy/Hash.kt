package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Deterministic randomness for the galaxy: every star, planet and link is a pure function of the galaxy's seed and its
 * place, so any server or client generates the same thing in any order. SplitMix64 throughout.
 */
object Hash {
	/** SplitMix64's finaliser: a well-mixed 64 bits from [x]. */
	fun mix(x: Long): Long {
		var z = x + -0x61c8864680b583ebL
		z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
		z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
		return z xor (z ushr 31)
	}

	/** [seed] mixed with each of [parts] in turn. */
	fun of(seed: Long, vararg parts: Long): Long {
		var h = mix(seed)
		for (p in parts) h = mix(h xor p)
		return h
	}
}

/** A stream of deterministic random numbers from one seed (SplitMix64). */
class SeededRandom(seed: Long) {
	private var state = Hash.mix(seed)

	fun nextLong(): Long {
		state += -0x61c8864680b583ebL
		return Hash.mix(state)
	}

	/** Uniform in [0, 1). */
	fun nextDouble(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53))

	/** Uniform in [from, until). */
	fun range(from: Double, until: Double): Double = from + (until - from) * nextDouble()

	/** Uniform in [0, n). */
	fun nextInt(n: Int): Int = ((nextLong() ushr 33) % n).toInt()

	/** A standard normal (Box–Muller). */
	fun gaussian(): Double {
		val u = 1.0 - nextDouble()
		return sqrt(-2.0 * ln(u)) * cos(2.0 * PI * nextDouble())
	}

	/** A Poisson count of mean [mean]: by multiplication when small, by its normal approximation when large. */
	fun poisson(mean: Double): Int {
		if (mean <= 0.0) return 0
		if (mean > 60.0) return maxOf(0, (mean + sqrt(mean) * gaussian() + 0.5).toInt())
		val limit = exp(-mean)
		var k = 0
		var p = nextDouble()
		while (p > limit) {
			k++
			p *= nextDouble()
		}
		return k
	}

	/** True with probability [p]. */
	fun chance(p: Double): Boolean = nextDouble() < p
}
