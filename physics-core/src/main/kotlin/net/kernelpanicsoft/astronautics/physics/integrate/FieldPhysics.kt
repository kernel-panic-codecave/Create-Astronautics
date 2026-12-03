package net.kernelpanicsoft.astronautics.physics.integrate

import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import kotlin.math.sqrt

/**
 * Matter in the compiled field (the same [FieldSet] light follows: LightPath): H is the 4D super-Hamiltonian with the
 * time momentum held at p_t = −1, H(x, p) = ½ (g^tt − 2 b·p + p·G p) with G = g^ij, b = g^ti, c = g^tt, so Hamilton's
 * equations hold for matter (H < 0) as for light (H = 0). From H and its derivatives at p = 0 and the unit p's:
 * c = 2 H(x, 0), b = −∂H/∂p(x, 0), G e_k = ∂H/∂p(x, e_k) + b. Then for a body moving at coordinate velocity v (units of
 * c, physics axes, geometric units):
 * - its momentum, from u = ∂H/∂p = G p − b and dt/dλ = T = b·p − c with v = u / T: (G − v ⊗ b) p = b − c v (linear);
 * - its coordinate acceleration a = d(u / T)/dλ / T, with du/dλ = H_px u − H_pp H_x (the field's Hessian at (x, p)) and
 *   dT/dλ = p·(∇b u) − ∇c·u − b·H_x (∇b, ∇c from the Hessian and gradient at p = 0);
 * - its clock's rate dτ/dt = √(−2H) / T (H = −m² / 2E²);
 * - the flow of space (the field's own observers' velocity) b / c.
 * Every registered field type alike: nothing per type.
 */
class FieldPhysics(val field: FieldSet) {
	private class Scratch {
		val zero = DoubleArray(3)
		val unit = DoubleArray(3)
		val out = DoubleArray(7)
		val hessian = DoubleArray(36)
		val c = DoubleArray(1)
		val b = DoubleArray(3)
		val gradC = DoubleArray(3)
		val gradB = Array(3) { DoubleArray(3) }
		val g = Array(3) { DoubleArray(3) }
		val m = Array(3) { DoubleArray(3) }
		val p = DoubleArray(3)
	}

	private val scratch = ThreadLocal.withInitial { Scratch() }

	/** g^tt, g^ti, g^ij at [x] into the scratch; with [gradients], ∇g^tt and ∇g^ti too. */
	private fun metric(x: DoubleArray, s: Scratch, gradients: Boolean) {
		field.evaluate(x, s.zero, s.out)
		s.c[0] = 2.0 * s.out[0]
		for (i in 0..2) {
			s.b[i] = -s.out[4 + i]
			s.gradC[i] = 2.0 * s.out[1 + i]
		}
		for (k in 0..2) {
			java.util.Arrays.fill(s.unit, 0.0)
			s.unit[k] = 1.0
			field.evaluate(x, s.unit, s.out)
			for (i in 0..2) s.g[i][k] = s.out[4 + i] + s.b[i]
		}
		if (gradients) {
			field.hessian(x, s.zero, s.hessian)
			// (∂b_i/∂x_j = −∂²H/∂p_i∂x_j at p = 0: Hessian entry 6 (3 + i) + j.)
			for (i in 0..2) for (j in 0..2) s.gradB[i][j] = -s.hessian[6 * (3 + i) + j]
		}
	}

	/** The momentum (p_t = −1) of a body at [x] moving at [v] (units of c) into [out]; false if there's none (singular). */
	fun momentum(x: DoubleArray, v: DoubleArray, out: DoubleArray): Boolean = momentum(x, v, out, scratch.get(), false)

	private fun momentum(x: DoubleArray, v: DoubleArray, out: DoubleArray, s: Scratch, gradients: Boolean): Boolean {
		metric(x, s, gradients)
		for (i in 0..2) for (j in 0..2) s.m[i][j] = s.g[i][j] - v[i] * s.b[j]
		val rhs = DoubleArray(3) { s.b[it] - s.c[0] * v[it] }
		return solve(s.m, rhs, out)
	}

	/**
	 * Coordinate acceleration d²x/dt² (units of c² per length) of a free body at [x] moving at [v] (units of c) into
	 * [out]; false (out zero) where it can't be had (its momentum singular, or dt/dλ = 0).
	 */
	fun acceleration(x: DoubleArray, v: DoubleArray, out: DoubleArray): Boolean {
		java.util.Arrays.fill(out, 0, 3, 0.0)
		val s = scratch.get()
		val p = s.p
		if (!momentum(x, v, p, s, true)) return false
		val t = s.b[0] * p[0] + s.b[1] * p[1] + s.b[2] * p[2] - s.c[0]
		// (T = dt/dλ is negative for a body at rest in a push faster than light (a warp bubble's: 1 / (1 − β²)); the
		// coordinate acceleration doesn't care which way λ runs, only that T isn't 0.)
		if (!(kotlin.math.abs(t) > 1e-12)) return false
		field.evaluate(x, p, s.out)
		val hx = doubleArrayOf(s.out[1], s.out[2], s.out[3])
		val u = doubleArrayOf(s.out[4], s.out[5], s.out[6])
		field.hessian(x, p, s.hessian)
		// du/dλ = H_px u + H_pp dp/dλ, dp/dλ = −H_x.
		val du = DoubleArray(3) { i ->
			var sum = 0.0
			for (j in 0..2) sum += s.hessian[6 * (3 + i) + j] * u[j] - s.hessian[6 * (3 + i) + 3 + j] * hx[j]
			sum
		}
		// dT/dλ = p·(∇b u) − ∇c·u − b·H_x.
		var dt = 0.0
		for (i in 0..2) {
			var gu = 0.0
			for (j in 0..2) gu += s.gradB[i][j] * u[j]
			dt += p[i] * gu - s.gradC[i] * u[i] - s.b[i] * hx[i]
		}
		// (Moving sources (a carried bubble): H depends on t, so p_t changes (dp_t/dλ = −∂H/∂t), and u and T with it
		// (∂u/∂p_t = b, ∂T/∂p_t = c), and both explicitly ((∂u/∂t) dt/dλ; ∂T/∂t = −∂c/∂t + p·∂b/∂t at p_t = −1).)
		val time = DoubleArray(8)
		if (field.timeTerms(x, p, time)) {
			val dpt = time[0]
			for (i in 0..2) du[i] += s.b[i] * dpt + time[1 + i] * t
			dt += s.c[0] * dpt + (-time[4] + p[0] * time[5] + p[1] * time[6] + p[2] * time[7]) * t
		}
		for (i in 0..2) out[i] = (du[i] / t - u[i] * dt / (t * t)) / t
		return out.all { it.isFinite() }.also { if (!it) java.util.Arrays.fill(out, 0, 3, 0.0) }
	}

	/**
	 * How fast a clock at [x] moving at [v] (units of c) runs against coordinate time: √(−2H) / T; 0 where the motion
	 * isn't timelike (at or past the local speed of light, or behind a horizon).
	 */
	fun properTimeRate(x: DoubleArray, v: DoubleArray): Double {
		val s = scratch.get()
		val p = s.p
		if (!momentum(x, v, p, s, false)) return 0.0
		val t = s.b[0] * p[0] + s.b[1] * p[1] + s.b[2] * p[2] - s.c[0]
		if (!(t > 0.0)) return 0.0
		field.evaluate(x, p, s.out)
		val h = s.out[0]
		return if (h < 0.0) sqrt(-2.0 * h) / t else 0.0
	}

	/** The flow of space at [x] (units of c): the velocity of the field's own observers, g^ti / g^tt, into [out]. */
	fun flow(x: DoubleArray, out: DoubleArray): DoubleArray {
		val s = scratch.get()
		metric(x, s, false)
		for (i in 0..2) out[i] = if (s.c[0] != 0.0) s.b[i] / s.c[0] else 0.0
		return out
	}

	/** g^tt at [x] (negative outside horizons, where the field's observers exist). */
	fun inverseTimeTime(x: DoubleArray): Double {
		val s = scratch.get()
		field.evaluate(x, s.zero, s.out)
		return 2.0 * s.out[0]
	}

	private fun solve(m: Array<DoubleArray>, rhs: DoubleArray, out: DoubleArray): Boolean {
		val a = m[0][0]; val b = m[0][1]; val c = m[0][2]
		val d = m[1][0]; val e = m[1][1]; val f = m[1][2]
		val g = m[2][0]; val h = m[2][1]; val i = m[2][2]
		val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
		if (!(kotlin.math.abs(det) > 1e-300)) return false
		val x0 = rhs[0]; val x1 = rhs[1]; val x2 = rhs[2]
		out[0] = ((e * i - f * h) * x0 + (c * h - b * i) * x1 + (b * f - c * e) * x2) / det
		out[1] = ((f * g - d * i) * x0 + (a * i - c * g) * x1 + (c * d - a * f) * x2) / det
		out[2] = ((d * h - e * g) * x0 + (b * g - a * h) * x1 + (a * e - b * d) * x2) / det
		return out.all { it.isFinite() }
	}
}
