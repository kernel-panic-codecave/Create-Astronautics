package net.kernelpanicsoft.astronautics.physics.spacetime.field

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * One mouth of a Morris–Thorne wormhole at ([cx], [cy], [cz]): its throat a sphere of radius [throat] (b), and a
 * redshift `Φ = −μ / r` ([redshift] μ, blocks: the mouth pulls like a mass μ and slows clocks near it), so
 * `ds² = −e^{2Φ} dt² + dl² + r² dΩ²` with the Ellis shape `r² = l² + b²`: on this mouth's side, in the world's own
 * coordinates (r the distance from the centre), the radial direction stretched by `1 / (1 − b²/r²)`.
 *
 * As the inverse metric adds it: `δg^{tt} = 1 − e^{2μ/r}`, `δg^{ij} = −b² x_i x_j / r⁴` (the stretch's inverse: the
 * radial part `1 − b²/r²`, zero at the throat). Outside the throat only; what reaches the throat comes out of the other
 * mouth (the game moves it across: one chart holds one side).
 */
class MorrisThorneMouth(val cx: Double, val cy: Double, val cz: Double, val throat: Double, val redshift: Double = 0.0) : MetricSource {
	override fun contribute(t: Double, x: Double, y: Double, z: Double, out: FieldSample) {
		val p = doubleArrayOf(x - cx, y - cy, z - cz)
		val r2 = maxOf(p[0] * p[0] + p[1] * p[1] + p[2] * p[2], 1e-12)
		val r = sqrt(r2)
		// Redshift: g^tt = −e^{2μ/r}; ∂_k = (2μ / r²) e^{2μ/r} x_k / r.
		if (redshift != 0.0) {
			val e = exp(2.0 * redshift / r)
			out.add(0, 0, 1.0 - e)
			for (k in 0..2) out.addDerivative(k + 1, 0, 0, 2.0 * redshift * e / (r2 * r) * p[k])
		}
		// Shape: δg^ij = −b² x_i x_j / r⁴; ∂_k = −b² ((δ_ik x_j + x_i δ_jk) / r⁴ − 4 x_i x_j x_k / r⁶).
		val b2 = throat * throat
		val r4 = r2 * r2
		val r6 = r4 * r2
		for (i in 0..2) for (j in i..2) {
			out.add(i + 1, j + 1, -b2 * p[i] * p[j] / r4)
			for (k in 0..2) {
				val delta = (if (i == k) p[j] else 0.0) + (if (j == k) p[i] else 0.0)
				out.addDerivative(k + 1, i + 1, j + 1, -b2 * (delta / r4 - 4.0 * p[i] * p[j] * p[k] / r6))
			}
		}
	}
}
