package net.kernelpanicsoft.astronautics.physics.wormhole

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * A traversable wormhole's throat, from one mouth to the other: space round its middle is a neck, each sphere round it
 * of radius r(l) at proper distance l along it (ds² = dl² + r(l)² dΩ², no time part: clocks along it keep together).
 * A tunnel of radius [radius] (b₀) and [length] (T) in the middle, r = b₀ for |l| ≤ T/2; past it Ellis's flare,
 * r = √((|l| − T/2)² + b₀²), out to each [mouth] (R, a sphere in ordinary flat space round the mouth's centre), where
 * the throat meets the world. Side −1 is mouth A's, +1 mouth B's.
 *
 * Light ([pass], [trace]) keeps its impact parameter h (r² dψ/dλ, constant: unit speed, dl/dλ² + h²/r² = 1) and sweeps an
 * angle ψ round the throat's sphere as it goes. Light with h < b₀ gets through to the other mouth; with b₀ ≤ h it turns
 * back where r = h and leaves by the mouth it came in. Over the flare, with s = |l| − T/2 = b₀ tan θ, the sweep is
 * ∫ h / √(b₀² − h² cos²θ) dθ; over the tunnel, T h / (b₀ √(b₀² − h²)). (Zero length and a far mouth: Ellis's wormhole,
 * whose sweeps are elliptic: through 2(h/b₀)K(h/b₀), turning back π + its bending 2K(b₀/h) − π.)
 */
class Throat(val radius: Double, val length: Double, val mouth: Double) {
	init {
		require(radius > 0.0) { "a throat's radius must be positive" }
		require(length >= 0.0) { "a throat's length can't be negative" }
		require(mouth > radius) { "a mouth must be wider than its throat" }
	}

	/** How far each flare runs (proper distance, from the tunnel's end to the mouth): √(R² − b₀²). */
	val flare: Double = sqrt(mouth * mouth - radius * radius)

	/** How far it is from the middle to each mouth (proper distance): T/2 + the flare. */
	val halfLength: Double = length / 2.0 + flare

	/** The radius of the throat's sphere at [l] (|l| ≤ [halfLength]). */
	fun r(l: Double): Double {
		val s = abs(l) - length / 2.0
		return if (s <= 0.0) radius else sqrt(s * s + radius * radius)
	}

	/** Where (l) on [side]'s flare (−1 A's, +1 B's) the throat's sphere has radius [r] (b₀ ≤ r ≤ R). */
	fun lAt(r: Double, side: Int): Double = side * (length / 2.0 + sqrt((r * r - radius * radius).coerceAtLeast(0.0)))

	/** The flare's angle θ (s = b₀ tan θ) at [l]: 0 at the tunnel's end, its mouth's [thetaMouth]. */
	private fun theta(l: Double): Double = atan(((abs(l) - length / 2.0).coerceAtLeast(0.0)) / radius)

	/** The flare's angle at the mouths. */
	val thetaMouth: Double = atan(flare / radius)

	/** Where light ends: by mouth [side] (−1 A's, +1 B's), having swept [sweep] radians round the throat. */
	data class Exit(val side: Int, val sweep: Double)

	/**
	 * Light coming in at a mouth with impact parameter [h] (≥ 0): through to the other mouth (h < b₀) or back out of
	 * its own; its sweep. From A (side −1) unless [from] says B.
	 */
	fun pass(h: Double, from: Int = -1): Exit = trace(from * halfLength, h, -from)

	/**
	 * Light at [l] heading along l by [heading] (+1 toward B, −1 toward A) with impact parameter [h] (≤ r(l)): where it
	 * leaves, and its sweep.
	 */
	fun trace(l: Double, h: Double, heading: Int): Exit {
		require(heading == 1 || heading == -1) { "heading is ±1" }
		require(h >= 0.0) { "h is a magnitude" }
		require(h <= r(l) * (1.0 + 1e-9)) { "h ($h) is more than the throat's radius there (${r(l)})" }
		val side = if (l > 0.0) 1 else if (l < 0.0) -1 else heading
		val inTunnel = abs(l) <= length / 2.0
		// Heading out along its own flare (away from the middle): straight on to that mouth.
		if (!inTunnel && heading == side) return Exit(side, flareSweep(h, theta(l), thetaMouth))
		// Heading in: turns back on this flare if h ≥ b₀, where r = h.
		if (!inTunnel && h >= radius) {
			val turn = acos((radius / h).coerceIn(-1.0, 1.0))
			return Exit(side, flareSweep(h, turn, theta(l)) + flareSweep(h, turn, thetaMouth))
		}
		// Through: down this flare (if on one), along the tunnel, up the far flare.
		val toTunnel = if (inTunnel) 0.0 else flareSweep(h, 0.0, theta(l))
		val tunnelFrom = if (inTunnel) l else -heading * length / 2.0
		val along = abs(heading * length / 2.0 - tunnelFrom)
		return Exit(heading, toTunnel + tunnelSweep(h, along) + flareSweep(h, 0.0, thetaMouth))
	}

	/** The sweep over [along] of the tunnel: along · h / (b₀ √(b₀² − h²)). */
	private fun tunnelSweep(h: Double, along: Double): Double =
		if (along <= 0.0) 0.0 else along * h / (radius * sqrt((radius * radius - h * h).coerceAtLeast(1e-300)))

	/**
	 * The sweep over the flare from θ [a] to θ [b] (a ≤ b): ∫ h / √(b₀² − h² cos²θ) dθ. Where light turns (b₀ = h cos a)
	 * the integrand goes as 1/√(θ − a): taken with θ = a + (b − a) v² (dθ = 2(b − a) v dv), smooth.
	 */
	private fun flareSweep(h: Double, a: Double, b: Double): Double {
		if (b <= a || h == 0.0) return 0.0
		val span = b - a
		fun f(theta: Double) = h / sqrt((radius * radius - h * h * cos(theta) * cos(theta)).coerceAtLeast(1e-300))
		return gauss(0.0, 1.0) { v -> f(a + span * v * v) * 2.0 * span * v }
	}

	companion object {
		/** Composite Gauss–Legendre (5 points, [PIECES] pieces) of [f] over [a]..[b]. */
		private const val PIECES = 400
		private val NODES = doubleArrayOf(-0.9061798459386640, -0.5384693101056831, 0.0, 0.5384693101056831, 0.9061798459386640)
		private val WEIGHTS = doubleArrayOf(0.2369268850561891, 0.4786286704993665, 0.5688888888888889, 0.4786286704993665, 0.2369268850561891)

		internal fun gauss(a: Double, b: Double, f: (Double) -> Double): Double {
			val h = (b - a) / PIECES
			var sum = 0.0
			for (k in 0 until PIECES) {
				val mid = a + (k + 0.5) * h
				for (j in NODES.indices) sum += WEIGHTS[j] * f(mid + 0.5 * h * NODES[j])
			}
			return 0.5 * h * sum
		}

		/** The complete elliptic integral of the first kind K(k), by the arithmetic–geometric mean. */
		fun ellipticK(k: Double): Double {
			var a = 1.0
			var g = sqrt(1.0 - k * k)
			repeat(40) {
				val next = 0.5 * (a + g)
				g = sqrt(a * g)
				a = next
			}
			return PI / (2.0 * a)
		}
	}
}
