package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A planet's air as light goes through it (docs/space.md: the sky): its star's light scattered by the air itself
 * (Rayleigh's: blue far more than red, so blue days, and red where it's come a long way through) and by haze and dust
 * (Mie's, mostly onward: a glow round the star), falling off with height, over a globe [radius] blocks wide from its
 * middle, down by e each [scale] blocks. [thick] is how much air there is (Earth's, 1), [dust] how much haze,
 * [rust] (0 to 1) how much of that is coarse, as iron's dust is, and `colour` what it gives back of what falls on it (iron's
 * keeps the blue).
 *
 * What's seen from a place is worked out into a small table ([view]), not at every pixel: the star moves slowly, and
 * the same table's the sky from the ground, the rim of the globe from orbit, and the haze over what's far off.
 */
class Atmosphere(val radius: Double, val scale: Double, val thick: Double, val dust: Double, val rust: Double = 0.0, colour: Int = 0xFFFFFF) {
	/** The top of the air: nothing to speak of over it. */
	val top: Double = radius + scale * HEIGHTS

	/** How deep the air is, straight up, to what it scatters (red, green and blue), and to its haze. */
	val air = DoubleArray(3) { AIR[it] * thick }
	val haze = HAZE * dust

	/** How much of what falls on its haze is given back. */
	val given = DoubleArray(3) { ((colour shr (16 - 8 * it)) and 0xFF) / 255.0 }

	/**
	 * How strongly its haze scatters each onward. (Iron's dust is coarse, and what's red goes round it wider than what's blue: so a rusty
	 * world's sky is tan all over, with a small blue glow at its star.)
	 */
	val onward = doubleArrayOf(G - 0.28 * rust, G - 0.25 * rust, G - 0.08 * rust)

	/** How deep its ozone is to each. */
	val ozone = DoubleArray(3) { OZONE[it] * min(thick, 1.0) }

	/** How much of the star's light comes through to each height, from each angle: [PASS_H] by [PASS_A] by colour. */
	private val passed: FloatArray by lazy {
		val out = FloatArray(PASS_H * PASS_A * 3)
		val depth = DoubleArray(3)
		for (i in 0 until PASS_H) for (j in 0 until PASS_A) {
			val r = radius + (top - radius) * (i / (PASS_H - 1.0)).pow(2)
			val m = angle(j / (PASS_A - 1.0))
			depths(r, m, depth)
			for (c in 0..2) out[(i * PASS_A + j) * 3 + c] = exp(-depth[c]).toFloat()
		}
		out
	}

	/** How much of the star's light comes through ([PASS_H] heights up by [PASS_A] angles by red, green and blue), for a shader's own sum. */
	fun passes(): FloatArray = passed

	/** How the table's angles (the cosine from straight up) are spread: closest about the horizon. */
	private fun angle(s: Double): Double = (2.0 * s - 1.0).let { if (it < 0) -it * it else it * it } * 1.0

	/** How deep the air is from [r] (from the globe's middle) at a cosine [m] from straight up, out to its top: all of it, if the globe's in the way. */
	private fun depths(r: Double, m: Double, out: DoubleArray) {
		out.fill(0.0)
		val b = r * m
		val inside = b * b - r * r + radius * radius
		if (m < 0 && inside > 0) { out.fill(1.0e3); return }
		val end = -b + sqrt(max(b * b - r * r + top * top, 0.0))
		val n = 40
		var before = 0.0
		for (k in 1..n) {
			val s = end * (k / n.toDouble()).pow(2)
			val at = 0.5 * (before + s); val step = s - before
			before = s
			val h = (sqrt(r * r + at * at + 2.0 * at * b) - radius) / scale
			val a = exp(-h) * step / scale
			val z = exp(-h / HAZE_SCALE) / HAZE_SCALE * step / scale * haze * HAZE_LOST
			val o = max(0.0, 1.0 - abs(h - 3.0) / 1.9) / 1.9 * step / scale
			for (c in 0..2) out[c] += air[c] * a + z + ozone[c] * o
		}
	}

	/** How much of the star's light ([out], red, green and blue) comes through to [r] from the middle, the star at a cosine [m] from straight up there. */
	fun through(r: Double, m: Double, out: DoubleArray) {
		val i = sqrt(((r - radius) / (top - radius)).coerceIn(0.0, 1.0)) * (PASS_H - 1)
		val j = ((if (m < 0) -sqrt(-m) else sqrt(m)).coerceIn(-1.0, 1.0) * 0.5 + 0.5) * (PASS_A - 1)
		val i0 = min(i.toInt(), PASS_H - 2); val j0 = min(j.toInt(), PASS_A - 2)
		val fi = i - i0; val fj = j - j0
		val at = (i0 * PASS_A + j0) * 3
		for (c in 0..2) {
			val a = passed[at + c] * (1 - fj) + passed[at + 3 + c] * fj
			val b = passed[at + PASS_A * 3 + c] * (1 - fj) + passed[at + PASS_A * 3 + 3 + c] * fj
			out[c] = a * (1 - fi) + b * fi
		}
	}

	/**
	 * The sky from [height] blocks over the globe's sea, its star [sun] radians over the level: [WIDE] steps round from
	 * towards the star to away from it (the other half its mirror) by [HIGH] up from the horizon to overhead, closest
	 * together at the horizon ([up]); each the light from there (red, green and blue; the star's own over the air, 1) and
	 * how much of what's behind comes through.
	 */
	fun view(height: Double, sun: Double): FloatArray {
		val out = FloatArray(WIDE * HIGH * 4)
		val r = radius + max(height, 1.0)
		val level = horizon(height)
		val sx = cos(sun); val sy = sin(sun)
		val hazy = DoubleArray(3)
		val light = DoubleArray(3); val lost = DoubleArray(3); val gone = DoubleArray(3)
		for (j in 0 until HIGH) for (i in 0 until WIDE) {
			val round = PI * i / (WIDE - 1)
			val e = up(j / (HIGH - 1.0), level)
			val dx = cos(e) * cos(round); val dy = sin(e); val dz = cos(e) * sin(round)
			// (Along the view, through the air: from where it comes into it to where it goes out.)
			val b = r * dy
			val across = b * b - r * r + top * top
			val k = (j * WIDE + i) * 4
			if (across <= 0.0 || (r > top && b > 0.0)) { out[k + 3] = 1f; continue }
			val from = max(-b - sqrt(across), 0.0)
			val end = -b + sqrt(across)
			// (Where along it it's lowest: the steps closest together there.)
			val low = (-b).coerceIn(from, end)
			val towards = dx * sx + dy * sy
			val pa = 3.0 / (16.0 * PI) * (1.0 + towards * towards)
			for (p in 0..2) onward[p].let { g -> hazy[p] = 3.0 / (8.0 * PI) * (1 - g * g) * (1 + towards * towards) / ((2 + g * g) * (1 + g * g - 2 * g * towards).pow(1.5)) }
			light.fill(0.0); lost.fill(0.0)
			fun leg(a: Double, c: Double) {
				if (c - a <= 0.0) return
				var before = a
				for (n in 1..STEPS) {
					val f = n / STEPS.toDouble()
					// (Toward the low end first or last, as this leg has it.)
					val s = if (a < low) a + (c - a) * (1 - (1 - f) * (1 - f)) else a + (c - a) * f * f
					val at = 0.5 * (before + s); val step = (s - before) / scale
					before = s
					val x = dx * at; val y = r + dy * at; val z = dz * at
					val q = sqrt(x * x + y * y + z * z)
					val h = max(q - radius, 0.0) / scale
					val da = exp(-h) * step
					val hz = exp(-h / HAZE_SCALE) / HAZE_SCALE * step * haze
					val oz = max(0.0, 1.0 - abs(h - 3.0) / 1.9) / 1.9 * step
					through(q, (x * sx + y * sy) / q, gone)
					val under = exp(-0.9 * h)
					val m = (x * sx + y * sy) / q
					val twice = AGAIN * soft(m)
					val long = min(0.42 / max(m + 0.12, 0.03), 3.5)
					for (p in 0..2) {
						val extinct = air[p] * da + hz * HAZE_LOST + ozone[p] * oz
						// (What's scattered more than once, by how high the star is there: even all round, and on into the
						// planet's shadow, where the air over it is still lit: redder low down, blue by the ozone's keeping the rest.)
						val again = (air[p] * da + hz * given[p]) * twice * exp(-(air[p] * under + ozone[p] * 2.0) * long)
						light[p] += exp(-lost[p] - 0.5 * extinct) * (gone[p] * (air[p] * da * pa + hz * given[p] * hazy[p]) + again)
						lost[p] += extinct
					}
				}
			}
			leg(from, low); leg(low, end)
			for (p in 0..2) out[k + p] = light[p].toFloat()
			out[k + 3] = exp(-(lost[0] + lost[1] + lost[2]) / 3.0).toFloat()
		}
		return out
	}

	/** How far over or under the level (radians) the globe's edge is seen from [height]. */
	fun horizon(height: Double): Double = -acos((radius / (radius + max(height, 1.0))).coerceIn(0.0, 1.0))

	companion object {
		/** A [view]'s size: steps round, half the way, and up. */
		const val WIDE = 48
		const val HIGH = 64

		/** [passes]' size: heights, and angles. */
		const val PASS_H = 48
		const val PASS_A = 128

		/** How deep Earth's air is straight up, to red, green and blue; its haze; its ozone (what it takes, which keeps dusk overhead blue). */
		private val AIR = doubleArrayOf(0.0464, 0.1085, 0.2648)
		private const val HAZE = 0.0100
		private val OZONE = doubleArrayOf(0.0125, 0.0350, 0.0017)

		/** How low haze lies against the air, and what's lost in it over what it scatters. */
		private const val HAZE_SCALE = 0.15
		private const val HAZE_LOST = 1.11

		/** How strongly haze scatters onward. */
		private const val G = 0.78

		/** How much light is scattered again. */
		private const val AGAIN = 0.05

		/** How many [scale]s high the air is taken to go. */
		private const val HEIGHTS = 10.0

		private const val STEPS = 24

		/** How far up from the horizon (at [level]) a table's row [s] (0 to 1) looks: closer together toward it. */
		fun up(s: Double, level: Double): Double = level + (PI / 2 - level) * s * s

		/** A star's light on air it's barely over the edge for. */
		private fun soft(m: Double): Double = 1.0 / (1.0 + exp(-35.0 * m))
	}
}
