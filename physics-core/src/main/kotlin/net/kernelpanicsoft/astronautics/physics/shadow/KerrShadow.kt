package net.kernelpanicsoft.astronautics.physics.shadow

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A Kerr hole's shadow as a distant observer sees it (Bardeen 1973): the edge of the light it captures, the images of
 * its spherical photon orbits. In units of its mass M, on the observer's sky round the hole's centre: α across the spin
 * axis (negative toward the side turning toward the observer, which the spin flattens), β along the spin axis as seen.
 * Spin χ (a / M, |χ| < 1), seen at inclination i from the spin axis.
 *
 * For a photon orbit at r between the prograde and retrograde ones, its impact parameters are
 * ξ = (r²(3 − r) − χ²(r + 1)) / (χ(r − 1)) and η = r³(4χ² − r(r − 3)²) / (χ²(r − 1)²), and it's seen at
 * α = −ξ / sin i, β = ±√(η + χ² cos² i − ξ² cot² i). Without spin the shadow's a circle of radius 3√3.
 */
object KerrShadow {
	/** The shadow's radius without spin (M): 3√3, the critical impact parameter. */
	val SCHWARZSCHILD = 3.0 * sqrt(3.0)

	/** Below this spin the shadow's taken as round. */
	private const val ROUND = 1e-4

	/** How near the spin axis (radians) an observer's taken to be: on it, the formula divides by nothing. */
	private const val NEAR_AXIS = 1e-3

	/** The prograde (χ > 0: smaller) or retrograde photon orbit's radius (M): 2(1 + cos(⅔ arccos(∓χ))). */
	fun photonOrbit(chi: Double, prograde: Boolean): Double = 2.0 * (1.0 + cos(2.0 / 3.0 * acos(if (prograde) -chi else chi)))

	/**
	 * The edge as (α, β) points (M), [samples] photon orbits a side, the upper side then the lower back again: a closed
	 * loop round the centre. Negative [chi] turns the other way (α mirrored).
	 */
	fun outline(chi: Double, inclination: Double, samples: Int = 256): List<DoubleArray> {
		val a = abs(chi)
		if (a < ROUND) return List(2 * samples) { k -> val t = PI * k / samples; doubleArrayOf(SCHWARZSCHILD * cos(t), SCHWARZSCHILD * sin(t)) }
		val i = inclination.coerceIn(NEAR_AXIS, PI - NEAR_AXIS)
		val r1 = photonOrbit(a, true)
		val r2 = photonOrbit(a, false)
		val upper = ArrayList<DoubleArray>()
		for (k in 0..samples) {
			val r = r1 + (r2 - r1) * k / samples
			val xi = (r * r * (3.0 - r) - a * a * (r + 1.0)) / (a * (r - 1.0))
			val eta = r * r * r * (4.0 * a * a - r * (r - 3.0) * (r - 3.0)) / (a * a * (r - 1.0) * (r - 1.0))
			val b2 = eta + a * a * cos(i) * cos(i) - xi * xi / (tan(i) * tan(i))
			if (b2 < 0.0) continue
			val alpha = -xi / sin(i) * (if (chi < 0.0) -1.0 else 1.0)
			upper += doubleArrayOf(alpha, sqrt(b2))
		}
		// (Seen near the axis, only orbits near one r show: a ring of nearly one point; it closes round as a circle.)
		if (upper.size < 2) return outline(0.0, inclination, samples).map { p -> doubleArrayOf(p[0] * radiusNearAxis(a), p[1] * radiusNearAxis(a)) }
		return upper + upper.reversed().map { doubleArrayOf(it[0], -it[1]) }
	}

	/** Seen down the spin axis, the shadow's radius (M) over the round one's: √(η + χ²) at the orbit with ξ = 0. */
	private fun radiusNearAxis(a: Double): Double {
		// ξ falls from prograde to retrograde: bisect for its zero.
		var lo = photonOrbit(a, true)
		var hi = photonOrbit(a, false)
		fun xi(r: Double) = (r * r * (3.0 - r) - a * a * (r + 1.0)) / (a * (r - 1.0))
		repeat(60) { val mid = 0.5 * (lo + hi); if (xi(mid) > 0.0) lo = mid else hi = mid }
		val r = 0.5 * (lo + hi)
		val eta = r * r * r * (4.0 * a * a - r * (r - 3.0) * (r - 3.0)) / (a * a * (r - 1.0) * (r - 1.0))
		return sqrt(eta + a * a) / SCHWARZSCHILD
	}

	/**
	 * The edge's distance from the centre (M) in [bins] equal angles round it, bin k at (k + ½) 2π / [bins] from +α
	 * toward +β: where a ray from the centre at that angle leaves the outline.
	 */
	fun radii(chi: Double, inclination: Double, bins: Int, samples: Int = 256): DoubleArray {
		val loop = outline(chi, inclination, samples)
		return DoubleArray(bins) { k ->
			val angle = (k + 0.5) * 2.0 * PI / bins
			val dx = cos(angle)
			val dy = sin(angle)
			var best = 0.0
			for (j in loop.indices) {
				val p = loop[j]
				val q = loop[(j + 1) % loop.size]
				// The ray t (dx, dy), t > 0, against the edge p + s (q - p), s in [0, 1].
				val ex = q[0] - p[0]
				val ey = q[1] - p[1]
				val det = dx * ey - dy * ex
				if (abs(det) < 1e-15) continue
				val t = (p[0] * ey - p[1] * ex) / det
				val s = (p[0] * dy - p[1] * dx) / det
				if (t > 0.0 && s in 0.0..1.0 && t > best) best = t
			}
			if (best > 0.0) best else loop.maxOf { sqrt(it[0] * it[0] + it[1] * it[1]) }
		}
	}

	/** The angle (radians, 0..2π) of the point (α, β) round the centre from +α toward +β. */
	fun angleOf(alpha: Double, beta: Double): Double = (atan2(beta, alpha) + 2.0 * PI) % (2.0 * PI)
}
