package net.kernelpanicsoft.relativity.physics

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
 * S(b, u), less asin(b u) (what it is with no hole), by x and y = u / uₜ ([cameraTable]), bilinear.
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

	/** Heading out with b under the edge (it never turns): its sweep from u out to far off, ∫₀ᵘ directly. */
	private fun sweepOut(b: Double, u: Double): Double {
		val inverse = 1.0 / (b * b)
		return gauss(0.0, u) { w -> 1.0 / sqrt(inverse - w * w + 2.0 * w * w * w) }
	}

	/** The tables' sizes. */
	const val TURN_SAMPLES = 128
	const val CAMERA_X = 96
	const val CAMERA_Y = 96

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
	 * The camera table's columns and rows: x = 1 − (1 − t)², closer together by the shadow's edge, and y = 1 − s², s
	 * from 1 at u = 0 to 0 at the turn (where S goes as √(1 − y)); t and s evenly spaced.
	 */
	fun columnOf(x: Double) = 1.0 - sqrt((1.0 - x).coerceIn(0.0, 1.0))
	fun rowOf(y: Double) = 1.0 - sqrt((1.0 - y).coerceIn(0.0, 1.0))

	private fun cameraX(i: Int) = (1.0 - (1.0 - i.toDouble() / (CAMERA_X - 1)).let { it * it }).coerceIn(1e-6, 1.0 - 1e-7)

	private fun cameraY(j: Int) = (1.0 - (1.0 - j.toDouble() / (CAMERA_Y - 1)).let { it * it }).coerceAtMost(1.0 - 1e-7)

	/** S(b, u) − asin(min(b u, 1)) by x (columns, [columnOf]) and y = u / uₜ (rows, [rowOf]): CAMERA_X × CAMERA_Y, row by row. */
	val cameraTable: FloatArray by lazy {
		FloatArray(CAMERA_X * CAMERA_Y) { k ->
			val b = EDGE / cameraX(k % CAMERA_X)
			val u = turn(b) * cameraY(k / CAMERA_X)
			(sweep(b, u) - asin((b * u).coerceAtMost(1.0))).toFloat()
		}
	}

	/** The turn from the tables, as the GPU works it out (hole.glsl); null if captured. */
	fun tabled(r: Double, psi: Double): Double? {
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		val inward = cos(psi) > 0.0
		if (b <= EDGE) return if (inward) null else sweepOut(b, 1.0 / r) - (PI - psi)
		val x = EDGE / b
		val ut = lerp1(turnTable, columnOf(x)) / b
		val u = 1.0 / r
		val camera = asin((b * u).coerceAtMost(1.0)) + lerp2(cameraTable, columnOf(x), rowOf(u / ut))
		val half = 0.5 * (PI + bendTabled(x))
		val total = if (inward) 2.0 * half - camera else camera
		return total - (PI - psi)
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

	private fun lerp2(table: FloatArray, x: Double, y: Double): Double {
		val i = x.coerceIn(0.0, 1.0) * (CAMERA_X - 1)
		val j = y.coerceIn(0.0, 1.0) * (CAMERA_Y - 1)
		val k = minOf(i.toInt(), CAMERA_X - 2)
		val l = minOf(j.toInt(), CAMERA_Y - 2)
		val fx = i - k
		val fy = j - l
		fun at(a: Int, c: Int) = table[c * CAMERA_X + a].toDouble()
		val lower = at(k, l) + (at(k + 1, l) - at(k, l)) * fx
		val upper = at(k, l + 1) + (at(k + 1, l + 1) - at(k, l + 1)) * fx
		return lower + (upper - lower) * fy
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
