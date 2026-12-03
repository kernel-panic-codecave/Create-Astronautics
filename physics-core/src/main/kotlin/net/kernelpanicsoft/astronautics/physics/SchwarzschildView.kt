package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A Schwarzschild hole seen from a camera at rest at radius r (lengths in M, u = 1/r), exactly: light along a line of
 * sight ψ from the way to the hole has impact parameter b = r sin ψ / √(1 − 2/r) (a static observer's), and sweeps
 * round the hole, out to far off, by S(b, uₜ) − S(b, u) + S(b, uₜ) heading in (to where it turns, uₜ, and out again)
 * or S(b, u) heading out, S(b, u) = ∫₀ᵘ du′ / √(1/b² − u′² + 2u′³); heading in with b under the shadow's edge
 * b_c = 3√3, it's captured. Relative to a straight line (which sweeps π − ψ), it's turned toward the hole by the
 * difference ([turn]).
 *
 * For the GPU, the same from tables ([tabled]): the whole sweep far off to far off as [SchwarzschildDeflection]'s bend
 * (π + α, less its −ln(1 − x) part), x = b_c / b; where it turns, [turnTable] (uₜ b by x); and the camera's part
 * S(b, u), less asin(b u) (what it is with no hole), by x and y = u / uₜ ([pathTable]'s R), bilinear. Where light is
 * along its way ([along], [alongTabled]: the disk's crossings): S inverted ([pathTable]'s G; light under the edge,
 * falling in, its B and A and [fallTable]).
 */
object SchwarzschildView {
	val EDGE: Double = SchwarzschildDeflection.EDGE

	/** Where light of impact parameter [b] (> [EDGE]) turns: the least positive root of 1/b² − u² + 2u³. */
	fun turn(b: Double): Double {
		val inverse = 1.0 / (b * b)
		var lo = 0.0
		var hi = 1.0 / 3.0
		repeat(200) {
			val mid = 0.5 * (lo + hi)
			if (inverse - mid * mid + 2.0 * mid * mid * mid > 0.0) lo = mid else hi = mid
		}
		return lo
	}

	/**
	 * S(b, [u]): how far light of impact parameter [b] sweeps between far off and u (≤ where it turns). (u′ = uₜ(1 − v²):
	 * the integrand stays finite at the turn.)
	 */
	fun sweep(b: Double, u: Double): Double {
		val ut = turn(b)
		val inverse = 1.0 / (b * b)
		val from = sqrt((1.0 - u / ut).coerceIn(0.0, 1.0))
		if (from >= 1.0) return 0.0
		return gauss(from, 1.0) { v ->
			val w = ut * (1.0 - v * v)
			val f = inverse - w * w + 2.0 * w * w * w
			if (f <= 0.0) 0.0 else 2.0 * ut * v / sqrt(f)
		}
	}

	/**
	 * The turn (radians, toward the hole) of light seen at [psi] (from the way to the hole) from radius [r], exactly;
	 * null if it's captured. (r outside the photon sphere, 3.)
	 */
	fun turn(r: Double, psi: Double): Double? {
		require(r > 3.0) { "the camera ($r) must be outside the photon sphere" }
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		val inward = cos(psi) > 0.0
		if (b <= EDGE) return if (inward) null else sweepOut(b, 1.0 / r) - (PI - psi)
		val camera = sweep(b, 1.0 / r)
		val total = if (inward) 2.0 * sweep(b, turn(b)) - camera else camera
		return total - (PI - psi)
	}

	/**
	 * Light under the edge (b < b_c: it never turns): its sweep between far off and [u] (≤ 1/2, the horizon), ∫₀ᵘ
	 * directly (1/b² − u² + 2u³ stays positive).
	 */
	fun fall(b: Double, u: Double): Double = sweepOut(b, u)

	private fun sweepOut(b: Double, u: Double): Double {
		val inverse = 1.0 / (b * b)
		return gauss(0.0, u) { w -> 1.0 / sqrt(inverse - w * w + 2.0 * w * w * w) }
	}

	/** The turn table's size. */
	const val TURN_SAMPLES = 128

	/**
	 * uₜ b (1 far off, √3 at the edge) at x = 1 − (1 − t)² ([columnOf]), t = k / (TURN_SAMPLES − 1): by the edge it goes
	 * as √(b − b_c), so evenly in t.
	 */
	val turnTable: FloatArray by lazy {
		FloatArray(TURN_SAMPLES) { k ->
			val t = k.toDouble() / (TURN_SAMPLES - 1)
			val x = (1.0 - (1.0 - t) * (1.0 - t)).coerceIn(1e-6, 1.0 - 1e-9)
			val b = EDGE / x
			(turn(b) * b).toFloat()
		}
	}

	/**
	 * The tables' columns and rows: x = 1 − (1 − t)², closer together by the shadow's edge, and y = 1 − s², s from 1 at
	 * u = 0 to 0 at the turn (where S goes as √(1 − y)); t and s evenly spaced.
	 */
	fun columnOf(x: Double) = 1.0 - sqrt((1.0 - x).coerceIn(0.0, 1.0))
	fun rowOf(y: Double) = 1.0 - sqrt((1.0 - y).coerceIn(0.0, 1.0))

	/** The turn from the tables, as the GPU works it out (hole.glsl); null if captured. */
	fun tabled(r: Double, psi: Double): Double? {
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		val inward = cos(psi) > 0.0
		if (b <= EDGE) return if (inward) null else sweepOut(b, 1.0 / r) - (PI - psi)
		val x = EDGE / b
		val ut = lerp1(turnTable, columnOf(x)) / b
		val u = 1.0 / r
		val camera = asin((b * u).coerceAtMost(1.0)) + lerp4(0, columnOf(x), rowOf(u / ut))
		val half = 0.5 * (PI + bendTabled(x))
		val total = if (inward) 2.0 * half - camera else camera
		return total - (PI - psi)
	}

	/**
	 * Where light of impact parameter [b] is once it's swept [s] from far off (on its way in; out, the same u again):
	 * u, by bisection on the exact sweeps; for light that turns, s ≤ S(b, uₜ); for light under the edge, up to the
	 * horizon's, [fall] (b, 1/2).
	 */
	fun at(b: Double, s: Double): Double {
		val top = if (b > EDGE) turn(b) else 0.5
		var lo = 0.0
		var hi = top
		repeat(60) {
			val mid = 0.5 * (lo + hi)
			val sm = if (b > EDGE) sweep(b, mid) else fall(b, mid)
			if (sm < s) lo = mid else hi = mid
		}
		return 0.5 * (lo + hi)
	}

	/**
	 * Light seen at [psi] from [r] (the camera at rest), once it's swept [phi] round the hole from the camera: its u
	 * (the orbit itself), exactly; null if it's gone by then (fallen in, or far off).
	 */
	fun along(r: Double, psi: Double, phi: Double): Double? {
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		val s = pathSweep(b, 1.0 / r, cos(psi) > 0.0, phi, { u -> if (b > EDGE) sweep(b, u) else fall(b, u) },
			if (b > EDGE) sweep(b, turn(b)) else fall(b, 0.5)) ?: return null
		return at(b, s)
	}

	/**
	 * How far from far off (its sweep) light is once it's swept [phi] from the camera (at [u], heading [inward] or
	 * out): turning back out past where it turns ([half] its sweep to there), falling in till the horizon ([half] its
	 * sweep to there); null past far off or the horizon.
	 */
	private fun pathSweep(b: Double, u: Double, inward: Boolean, phi: Double, sweepTo: (Double) -> Double, half: Double): Double? {
		val camera = sweepTo(u)
		if (!inward) return (camera - phi).takeIf { it >= 0.0 }
		val s = camera + phi
		if (b <= EDGE) return s.takeIf { it <= half }
		return if (s <= half) s else (2.0 * half - s).takeIf { it >= 0.0 }
	}

	/**
	 * The path table: PATH × PATH texels, four tables (RGBA): R the camera's part of a turning light's sweep (S(b, u) −
	 * asin(min(b u, 1)), by [columnOf] x and [rowOf] y = u / uₜ); G where it is, u / uₜ, by [columnOf] x and w = s / S(b,
	 * uₜ); B a falling light's camera part ([fall] (b, u) − asin(min(b u, 1)), by [columnOf] x′ and y′ = 2u, x′ = b / b_c);
	 * A where it is, 2u, by [columnOf] x′ and w′ = s / [fall] (b, 1/2). Row by row, texel by texel.
	 */
	const val PATH = 96

	val pathTable: FloatArray by lazy {
		val data = FloatArray(4 * PATH * PATH)
		for (i in 0 until PATH) {
			val t = i.toDouble() / (PATH - 1)
			val x = (1.0 - (1.0 - t) * (1.0 - t)).coerceIn(1e-6, 1.0 - 1e-7)
			// Each column's whole way at once (a light's sweep along it, cumulative), its rows read off it.
			val b = EDGE / x
			val ut = turn(b)
			val inverse = 1.0 / (b * b)
			// Turning light: v = √(1 − u/uₜ), 1 far off to 0 at the turn; s(v) = ∫ᵥ¹ 2uₜv′ / √f dv′.
			val turning = Cumulative(WAY) { v ->
				val w = ut * (1.0 - v * v)
				val f = inverse - w * w + 2.0 * w * w * w
				if (f <= 0.0) 0.0 else 2.0 * ut * v / sqrt(f)
			}
			// Falling light (b = b_c x′): s(u) = ∫₀ᵘ 1 / √f, u to the horizon, 1/2.
			val bf = EDGE * x
			val inverseFall = 1.0 / (bf * bf)
			val falling = Cumulative(WAY) { r -> 1.0 / sqrt(inverseFall - (0.5 * r).let { it * it } + 2.0 * (0.5 * r).let { it * it * it }) * 0.5 }
			for (j in 0 until PATH) {
				val linear = j.toDouble() / (PATH - 1)
				val k = 4 * (j * PATH + i)
				val y = (1.0 - (1.0 - linear) * (1.0 - linear)).coerceAtMost(1.0 - 1e-7)
				// (s at u = uₜ y: from v = √(1 − y) out to far off, v = 1.)
				val camera = turning.total - turning.upTo(sqrt(1.0 - y))
				data[k] = (camera - asin((b * ut * y).coerceAtMost(1.0))).toFloat()
				// (Where s = S(b, uₜ) w: v where ∫ᵥ¹ = that.)
				val v = turning.where(turning.total - turning.total * linear)
				data[k + 1] = (1.0 - v * v).toFloat()
				val uf = 0.5 * linear
				data[k + 2] = (falling.upTo(linear) - asin((bf * uf).coerceAtMost(1.0))).toFloat()
				data[k + 3] = falling.where(falling.total * linear).toFloat()
			}
		}
		data
	}

	/** How finely [pathTable]'s columns are integrated. */
	private const val WAY = 4096

	/**
	 * ∫₀ᶻ [f] for z in 0..1, cumulative at [n] even steps (5-point Gauss each): [upTo] it at any z, and [where], the z
	 * it reaches a value at (linear between the steps, which are fine enough for that to be exact to ~10⁻⁷).
	 */
	private class Cumulative(private val n: Int, f: (Double) -> Double) {
		private val values = DoubleArray(n + 1)

		init {
			val nodes = doubleArrayOf(-0.9061798459386640, -0.5384693101056831, 0.0, 0.5384693101056831, 0.9061798459386640)
			val weights = doubleArrayOf(0.2369268850561891, 0.4786286704993665, 0.5688888888888889, 0.4786286704993665, 0.2369268850561891)
			val h = 1.0 / n
			for (k in 0 until n) {
				val mid = (k + 0.5) * h
				var sum = 0.0
				for (q in nodes.indices) sum += weights[q] * f(mid + 0.5 * h * nodes[q])
				values[k + 1] = values[k] + sum * 0.5 * h
			}
		}

		val total: Double get() = values[n]

		fun upTo(z: Double): Double {
			val i = z.coerceIn(0.0, 1.0) * n
			val k = minOf(i.toInt(), n - 1)
			return values[k] + (values[k + 1] - values[k]) * (i - k)
		}

		fun where(value: Double): Double {
			if (value <= 0.0) return 0.0
			if (value >= total) return 1.0
			var lo = 0
			var hi = n
			while (hi - lo > 1) {
				val mid = (lo + hi) / 2
				if (values[mid] < value) lo = mid else hi = mid
			}
			val span = values[hi] - values[lo]
			return (lo + if (span > 0.0) (value - values[lo]) / span else 0.0) / n
		}
	}

	/** A falling light's whole sweep to the horizon, plus its ln(1 − x′) part (it winds without limit as b nears b_c), at x′ on [columnOf]'s spacing. */
	val fallTable: FloatArray by lazy {
		FloatArray(BEND_SAMPLES) { k ->
			val t = k.toDouble() / (BEND_SAMPLES - 1)
			val x = (1.0 - (1.0 - t) * (1.0 - t)).coerceIn(1e-6, 1.0 - 1e-7)
			(fall(EDGE * x, 0.5) + ln(1.0 - x)).toFloat()
		}
	}

	/** [along], from the tables, as the GPU works it out (hole.glsl). */
	fun alongTabled(r: Double, psi: Double, phi: Double): Double? {
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		val u = 1.0 / r
		val inward = cos(psi) > 0.0
		if (b > EDGE) {
			val x = EDGE / b
			val t = columnOf(x)
			val ut = lerp1(turnTable, t) / b
			val half = 0.5 * (PI + bendTabled(x))
			val camera = asin((b * u).coerceAtMost(1.0)) + lerp4(0, t, rowOf(u / ut))
			val s = pathSweepOf(b, inward, phi, camera, half) ?: return null
			return ut * lerp4(1, t, s / half)
		}
		val x = b / EDGE
		val t = columnOf(x)
		val half = lerp1(fallTable, t) - ln(1.0 - x.coerceAtMost(1.0 - 1e-7))
		val camera = asin((b * u).coerceAtMost(1.0)) + lerp4(2, t, 2.0 * u)
		val s = pathSweepOf(b, inward, phi, camera, half) ?: return null
		return 0.5 * lerp4(3, t, s / half)
	}

	private fun pathSweepOf(b: Double, inward: Boolean, phi: Double, camera: Double, half: Double): Double? {
		if (!inward) return (camera - phi).takeIf { it >= 0.0 }
		val s = camera + phi
		if (b <= EDGE) return s.takeIf { it <= half }
		return if (s <= half) s else (2.0 * half - s).takeIf { it >= 0.0 }
	}

	/** [pathTable]'s channel [c] at (column [t], row [w]), each 0 to 1, bilinear. */
	private fun lerp4(c: Int, t: Double, w: Double): Double {
		val i = t.coerceIn(0.0, 1.0) * (PATH - 1)
		val j = w.coerceIn(0.0, 1.0) * (PATH - 1)
		val k = minOf(i.toInt(), PATH - 2)
		val l = minOf(j.toInt(), PATH - 2)
		fun at(a: Int, d: Int) = pathTable[4 * (d * PATH + a) + c].toDouble()
		val lower = at(k, l) + (at(k + 1, l) - at(k, l)) * (i - k)
		val upper = at(k, l + 1) + (at(k + 1, l + 1) - at(k, l + 1)) * (i - k)
		return lower + (upper - lower) * (j - l)
	}

	/** The bend table's size. */
	const val BEND_SAMPLES = 128

	/**
	 * Light's bend far off to far off, α, plus its −ln(1 − x) part (what's left is smooth to the edge), at x =
	 * 1 − (1 − t)² ([columnOf]), t = k / (BEND_SAMPLES − 1): closer together by the edge.
	 */
	val bendTable: FloatArray by lazy {
		FloatArray(BEND_SAMPLES) { k ->
			val t = k.toDouble() / (BEND_SAMPLES - 1)
			val x = (1.0 - (1.0 - t) * (1.0 - t)).coerceIn(0.0, 1.0 - 1e-7)
			if (x < 1e-9) 0f else (SchwarzschildDeflection.alpha(EDGE / x) + ln(1.0 - x)).toFloat()
		}
	}

	/** α at x, from [bendTable]. */
	fun bendTabled(x: Double): Double = lerp1(bendTable, columnOf(x.coerceIn(0.0, 1.0 - 1e-7))) - ln(1.0 - x.coerceIn(0.0, 1.0 - 1e-7))

	private fun lerp1(table: FloatArray, x: Double): Double {
		val i = x.coerceIn(0.0, 1.0) * (table.size - 1)
		val k = minOf(i.toInt(), table.size - 2)
		return table[k] + (table[k + 1] - table[k]) * (i - k)
	}

	/** Composite Gauss–Legendre (5 points, 200 pieces) over [a]..[b]. */
	private fun gauss(a: Double, b: Double, f: (Double) -> Double): Double {
		val pieces = 200
		val nodes = doubleArrayOf(-0.9061798459386640, -0.5384693101056831, 0.0, 0.5384693101056831, 0.9061798459386640)
		val weights = doubleArrayOf(0.2369268850561891, 0.4786286704993665, 0.5688888888888889, 0.4786286704993665, 0.2369268850561891)
		val h = (b - a) / pieces
		var sum = 0.0
		for (p in 0 until pieces) {
			val mid = a + (p + 0.5) * h
			for (n in nodes.indices) sum += weights[n] * f(mid + 0.5 * h * nodes[n])
		}
		return sum * 0.5 * h
	}
}
