package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.acosh
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * A free fall round a pull of [gm] (blocks³/s²; 0: none, a straight line): at time [epoch] (s) at [r0] moving at [v0]
 * (blocks, blocks/s, relative to what pulls), its place and velocity at any time in closed form, whatever the conic
 * (circle, ellipse, parabola, hyperbola). Universal variables (Battin; Curtis §3.7): Kepler's equation in the universal
 * anomaly χ, dt·√GM = r₀·v_r/√GM · χ² C(z) + (1 − α r₀) χ³ S(z) + r₀ χ, z = α χ², α = 2/r₀ − v₀²/GM, its derivative in χ
 * the distance (always positive), so solved by Newton kept inside a bracket; then Lagrange's f and g.
 */
class Conic(r0: DoubleArray, v0: DoubleArray, val gm: Double, val epoch: Double) {
	private val r0 = r0.copyOf()
	private val v0 = v0.copyOf()
	private val radius = sqrt(dot(r0, r0))
	private val radial = if (radius > 0.0) dot(r0, v0) / radius else 0.0

	/** α: the inverse semi-major axis (positive bound, zero parabolic, negative unbound). */
	val alpha: Double = if (gm > 0.0 && radius > 0.0) 2.0 / radius - dot(v0, v0) / gm else 0.0

	/** Its period (s) if bound, else infinite. */
	val period: Double = if (gm > 0.0 && alpha > 0.0) 2.0 * PI / sqrt(gm * alpha * alpha * alpha) else Double.POSITIVE_INFINITY

	/** Its place ([r]) and velocity ([v]) at [t] (either may be null). */
	fun at(t: Double, r: DoubleArray?, v: DoubleArray?) {
		var dt = t - epoch
		if (gm <= 0.0 || radius == 0.0) {
			for (k in 0..2) {
				r?.set(k, r0[k] + v0[k] * dt)
				v?.set(k, v0[k])
			}
			return
		}
		// (A bound orbit repeats: within a period, χ stays small.)
		if (period.isFinite()) dt -= period * floor(dt / period)
		val mu = sqrt(gm)
		val chi = solve(dt, mu)
		val z = alpha * chi * chi
		val c = stumpffC(z)
		val s = stumpffS(z)
		val f = 1.0 - chi * chi / radius * c
		val g = dt - chi * chi * chi * s / mu
		val at = DoubleArray(3) { f * r0[it] + g * v0[it] }
		r?.let { at.copyInto(it) }
		if (v != null) {
			val rn = sqrt(dot(at, at))
			val fDot = mu / (rn * radius) * (alpha * chi * chi * chi * s - chi)
			val gDot = 1.0 - chi * chi / rn * c
			for (k in 0..2) v[k] = fDot * r0[k] + gDot * v0[k]
		}
	}

	/** Its eccentricity, and how near and far it goes (blocks; infinite unbound). */
	val eccentricity: Double
	val periapsis: Double
	val apoapsis: Double

	/** When it's at its nearest: the last time or the next, whichever way it's going now (NaN with no pull). */
	val periapsisAt: Double

	init {
		// (From its angular momentum: e² = 1 − α h²/GM, q = (h²/GM)/(1 + e).)
		val p = if (gm > 0.0) max(dot(r0, r0) * dot(v0, v0) - dot(r0, v0) * dot(r0, v0), 0.0) / gm else 0.0
		eccentricity = sqrt(max(1.0 - alpha * p, 0.0))
		periapsis = p / (1.0 + eccentricity)
		apoapsis = if (alpha > 0.0) (1.0 + eccentricity) / alpha else Double.POSITIVE_INFINITY
		periapsisAt = if (gm > 0.0) epoch - (if (radial < 0.0) -1.0 else 1.0) * sincePeriapsis(radius) else Double.NaN
	}

	/** How long after its nearest it's [distance] out, on its way out (s): r = q + e χ² C(αχ²) there, χ counted from its nearest. */
	private fun sincePeriapsis(distance: Double): Double {
		if (eccentricity < 1e-12) return 0.0
		val w = max(distance - periapsis, 0.0) / eccentricity
		val z = alpha * w
		val chi = when {
			z > 1e-8 -> acos((1.0 - z).coerceIn(-1.0, 1.0)) / sqrt(alpha)
			z < -1e-8 -> acosh(1.0 - z) / sqrt(-alpha)
			else -> sqrt(2.0 * w) * (1.0 + z / 12.0)
		}
		return (periapsis * chi + eccentricity * chi * chi * chi * stumpffS(alpha * chi * chi)) / sqrt(gm)
	}

	/** When it's next [distance] out after time [after], going outwards or in ([outwards]): infinite if it never is. */
	fun reaches(distance: Double, after: Double, outwards: Boolean): Double {
		if (gm <= 0.0 || distance < periapsis || distance > apoapsis) return Double.POSITIVE_INFINITY
		val at = periapsisAt + (if (outwards) 1.0 else -1.0) * sincePeriapsis(distance)
		if (!period.isFinite()) return if (at > after) at else Double.POSITIVE_INFINITY
		val next = at + ceil((after - at) / period) * period
		return if (next > after) next else next + period
	}

	/** The same fall, re-anchored at [t] (its place and velocity there as the new start). */
	fun rebased(t: Double): Conic {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		at(t, r, v)
		return Conic(r, v, gm, t)
	}

	/** Kepler's equation's residual at χ, and its derivative (the distance there). */
	private fun residual(chi: Double, dt: Double, mu: Double, out: DoubleArray) {
		val z = alpha * chi * chi
		val c = stumpffC(z)
		val s = stumpffS(z)
		val k = radius * radial / mu
		out[0] = k * chi * chi * c + (1.0 - alpha * radius) * chi * chi * chi * s + radius * chi - mu * dt
		out[1] = k * chi * (1.0 - z * s) + (1.0 - alpha * radius) * chi * chi * c + radius
	}

	/** χ at [dt]: Newton from √GM |α| dt, kept inside a bracket (the residual rises with χ), bisecting where it'd leave. */
	private fun solve(dt: Double, mu: Double): Double {
		if (dt == 0.0) return 0.0
		val out = DoubleArray(2)
		// (A bracket: the residual's zero at χ = 0 is −√GM dt; step out till its sign turns.)
		var lo = 0.0
		var hi = 0.0
		var step = maxOf(mu * abs(dt) / radius, 1e-9)
		val sign = if (dt > 0.0) 1.0 else -1.0
		for (n in 0 until 200) {
			val probe = sign * step
			residual(probe, dt, mu, out)
			if (out[0] * sign >= 0.0) {
				if (sign > 0.0) hi = probe else lo = probe
				break
			}
			if (sign > 0.0) lo = probe else hi = probe
			step *= 2.0
		}
		var chi = if (alpha > 0.0) (mu * alpha * dt).coerceIn(lo, hi) else 0.5 * (lo + hi)
		for (n in 0 until 100) {
			residual(chi, dt, mu, out)
			if (out[0] > 0.0) hi = chi else lo = chi
			var next = chi - out[0] / out[1]
			if (next <= lo || next >= hi || next.isNaN()) next = 0.5 * (lo + hi)
			if (abs(next - chi) <= 1e-13 * maxOf(1.0, abs(chi))) return next
			chi = next
		}
		return chi
	}

	private companion object {
		fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

		/** Stumpff's C(z) = (1 − cos √z)/z (cosh past zero; its series near it). */
		fun stumpffC(z: Double): Double = when {
			z > 1e-6 -> (1.0 - cos(sqrt(z))) / z
			z < -1e-6 -> (cosh(sqrt(-z)) - 1.0) / -z
			else -> 0.5 - z / 24.0 + z * z / 720.0
		}

		/** Stumpff's S(z) = (√z − sin √z)/√z³ (sinh past zero; its series near it). */
		fun stumpffS(z: Double): Double = when {
			z > 1e-6 -> sqrt(z).let { (it - sin(it)) / (it * it * it) }
			z < -1e-6 -> sqrt(-z).let { (sinh(it) - it) / (it * it * it) }
			else -> 1.0 / 6.0 - z / 120.0 + z * z / 5040.0
		}
	}
}
