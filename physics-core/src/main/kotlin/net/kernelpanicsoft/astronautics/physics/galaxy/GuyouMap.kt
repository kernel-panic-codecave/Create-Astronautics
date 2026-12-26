package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A planet's flat ground as a map of its globe: Guyou's projection, each half of the globe a square. The ground is [half]
 * blocks from its middle to its east and west edges and half that to its north and south ones (x east, z south); a place on
 * the globe is a unit vector: x out through the ground's middle (latitude and longitude 0), y east of it, z north.
 *
 * Shapes are true everywhere but by four corners, 45° north and south a quarter of the way round either way, where the
 * ground would grow without end against the globe: out to [SQUASHED] of one (some 24° of the globe) it's squashed toward
 * it instead ([along]), so it's at most some two and a half times the globe's one way and half that the other. (Half a turn
 * round one on the ground is a whole one on the globe: two to one is the least it can be out of shape there.) Its east and west edges meet; its north edge meets itself turned half round
 * about a corner (x with [half] − x), and so its south one ([home]): a sphere. Its poles are half way between the corners
 * on their edges: ordinary places.
 *
 * It's the lemniscate sine, sl: from a square to the unit disc, that disc a half globe seen from its other side's middle
 * (stereographic).
 */
class GuyouMap(val half: Double) {
	/** The way out ([out]: x, y, z) of the place on the globe the ground at ([x], [z]) is, wherever past the edges it's asked. */
	fun toGlobe(x: Double, z: Double, out: DoubleArray) {
		disc(x, z, out)
		val re = out[0]
		val im = out[1]
		val back = out[2]
		val r = re * re + im * im
		out[0] = back * (1.0 - r) / (1.0 + r)
		// (The other half's disc is −1/z of what this one's would be: as far north, east the other way.)
		out[1] = back * 2.0 * re / (1.0 + r)
		out[2] = 2.0 * im / (1.0 + r)
	}

	/** The ground's place ([out]: x, z), inside its edges, of the place on the globe ([x], [y], [z]) out (a unit vector). */
	fun toGround(x: Double, y: Double, z: Double, out: DoubleArray) {
		val front = x >= 0.0
		val re = (if (front) y else -y) / (1.0 + abs(x))
		val im = z / (1.0 + abs(x))
		// (Turned an eighth, its corners on the axes; sl's inverse there; and back.)
		arcsl((re - im) * EIGHTH, (re + im) * EIGHTH, out)
		val east = (out[0] + out[1]) * EIGHTH / SIDE
		val north = (out[1] - out[0]) * EIGHTH / SIDE
		val cu = if (east < 0.0) -0.5 else 0.5
		val cv = if (north < 0.0) -0.5 else 0.5
		val off = hypot(east - cu, north - cv)
		val by = if (off < SQUASHED && off > 0.0) SQUASHED * back((off / SQUASHED) * (off / SQUASHED)) / off else 1.0
		val u = cu + (east - cu) * by
		out[0] = half * (if (front) u else if (u > 0.0) u - 1.0 else u + 1.0)
		out[1] = -half * (cv + (north - cv) * by)
	}

	/** How many blocks of ground there are at ([x], [z]) to one of the globe, were the globe as far round as the ground is wide (by a corner, the mean of the two ways). */
	fun scale(x: Double, z: Double): Double {
		val at = DoubleArray(4)
		disc(x, z, at)
		val re = (at[0] - at[1]) * EIGHTH
		val im = (at[0] + at[1]) * EIGHTH
		val a = re * re - im * im
		val b = 2.0 * re * im
		// (dz/dw = √(1 − z⁴); the globe's length 2|dz| / (1 + |z|²), of a globe 2 half round.)
		val slope = sqrt(hypot(1.0 - (a * a - b * b), -2.0 * a * b))
		// (And by how much the ground's squashed by a corner.)
		return PI * (1.0 + re * re + im * im) / (2.0 * slope * SIDE) * at[3]
	}

	/** Which way the globe's north is on the ground at ([x], [z]): radians clockwise from the ground's own (−z). */
	fun north(x: Double, z: Double): Double {
		val step = half * 1e-6
		fun at(x: Double, z: Double) = DoubleArray(3).also { toGlobe(x, z, it) }
		val here = at(x, z)
		val (e, w) = at(x + step, z) to at(x - step, z)
		val (n, s) = at(x, z - step) to at(x, z + step)
		var across = 0.0
		var along = 0.0
		for (i in 0..2) {
			val north = (if (i == 2) 1.0 else 0.0) - here[2] * here[i]
			across += north * (e[i] - w[i])
			along += north * (n[i] - s[i])
		}
		return atan2(across, along)
	}

	/**
	 * The ground's axes on the globe at ([x], [z]), wherever past the edges it's asked, into [out]: out, then the ground's east,
	 * then its north (unit vectors, square to one another: by a corner, where it's squashed, turned as the ground is on the whole).
	 */
	fun frame(x: Double, z: Double, out: DoubleArray) {
		val step = half * 1e-6
		fun at(x: Double, z: Double) = DoubleArray(3).also { toGlobe(x, z, it) }
		val s = at(x, z)
		val (e, w) = at(x + step, z) to at(x - step, z)
		val (n, o) = at(x, z - step) to at(x, z + step)
		fun flat(v: DoubleArray) { val d = v[0] * s[0] + v[1] * s[1] + v[2] * s[2]; for (k in 0..2) v[k] -= d * s[k] }
		val a = DoubleArray(3) { e[it] - w[it] }.also(::flat)
		val north = DoubleArray(3) { n[it] - o[it] }.also(::flat)
		val far = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
		for (k in 0..2) a[k] /= far
		val b = doubleArrayOf(s[1] * a[2] - s[2] * a[1], s[2] * a[0] - s[0] * a[2], s[0] * a[1] - s[1] * a[0])
		// (The turn nearest to what the ground does there.)
		val turn = atan2(-(0..2).sumOf { north[it] * a[it] }, far + (0..2).sumOf { north[it] * b[it] })
		val c = cos(turn)
		val sn = sin(turn)
		for (k in 0..2) { out[k] = s[k]; out[3 + k] = c * a[k] + sn * b[k]; out[6 + k] = c * b[k] - sn * a[k] }
	}

	/** ([x], [z]) as it is inside the edges ([out]: x, z, and 1, or −1 if what's there is turned half round to meet it). */
	fun home(x: Double, z: Double, out: DoubleArray) {
		var u = x / half
		var v = z / half
		v -= 2.0 * floor((v + 0.5) / 2.0)
		val turned = v >= 0.5
		if (turned) { v = 1.0 - v; u = 1.0 - u }
		out[0] = half * (u - 2.0 * floor((u + 1.0) / 2.0))
		out[1] = half * v
		out[2] = if (turned) -1.0 else 1.0
	}

	/** Where ([x], [z]) is on its half's disc ([out]: east, north, and 1 for the half round the ground's middle, −1 for the other; if there's room, how much bigger the ground is there for being squashed by a corner, the mean of the two ways). */
	private fun disc(x: Double, z: Double, out: DoubleArray) {
		home(x, z, out)
		var u = out[0] / half
		var v = -out[1] / half
		val front = abs(u) <= 0.5
		if (!front) u -= if (u > 0.0) 1.0 else -1.0
		// (Squashed by a corner: undone first. On the globe a way from one's as its square, unsquashed.)
		val cu = if (u < 0.0) -0.5 else 0.5
		val cv = if (v < 0.0) -0.5 else 0.5
		val off = hypot(u - cu, v - cv)
		val t = off / SQUASHED
		val by = if (t < 1.0 && t > 0.0) sqrt(along(t)) / t else 1.0
		u = cu + (u - cu) * by
		v = cv + (v - cv) * by
		val a = (u - v) * EIGHTH * SIDE
		val b = (u + v) * EIGHTH * SIDE
		// (sl(a + ib), by its sum's formula: sl(ib) = i sl(b), sl′(ib) = sl′(b).)
		sl(a, out)
		val sa = out[0]
		val da = out[1]
		sl(b, out)
		val sb = out[0]
		val db = out[1]
		val under = 1.0 - sa * sa * sb * sb
		val re = sa * db / under
		val im = sb * da / under
		out[0] = (re + im) * EIGHTH
		out[1] = (im - re) * EIGHTH
		out[2] = if (front) 1.0 else -1.0
		if (out.size > 3) out[3] = if (t < 1.0) sqrt(2.0 * t / speed(t)) else 1.0
	}

	companion object {
		/** How near a corner the ground's squashed, of its half's width: some 24° of the globe, the squash easing off over the last 9° or so of them. */
		const val SQUASHED = 0.36

		/** How far along the globe it goes evenly by a corner, of what it'd be were it even all the way out; how far out that is; and how it eases from there into what's unsquashed, at the same speed as it. */
		private const val EVEN = 0.85
		private const val EASES = 1.0 - 2.0 * (1.0 - EVEN) / (2.0 - EVEN)
		private const val EASE = (2.0 - EVEN) / (2.0 * (1.0 - EASES))

		/** How far along the globe from a corner the ground [t] of the way out of its squash is, of the same (t² with no squash); how fast that grows; and the way out it is, from it. */
		private fun along(t: Double): Double = EVEN * t + if (t > EASES) EASE * (t - EASES) * (t - EASES) else 0.0
		private fun speed(t: Double): Double = EVEN + if (t > EASES) 2.0 * EASE * (t - EASES) else 0.0
		private fun back(f: Double): Double =
			if (f <= EVEN * EASES) f / EVEN else EASES + (sqrt(EVEN * EVEN + 4.0 * EASE * (f - EVEN * EASES)) - EVEN) / (2.0 * EASE)

		private val EIGHTH = sqrt(0.5)

		/** The lemniscate's half length, ϖ: sl's half period. */
		private const val VARPI = 2.622057554292119

		/** A half globe's square's side, where sl is 1 (and i, −1, −i) at its corners. */
		private val SIDE = VARPI * EIGHTH

		/** sl's Fourier series' terms: the last some 10⁻¹⁶ of the first. */
		private val TERMS = DoubleArray(12) { n ->
			(if (n % 2 == 0) 1.0 else -1.0) * 4.0 * PI / VARPI * exp(-PI * (n + 0.5)) / (1.0 + exp(-PI * (2 * n + 1)))
		}

		/** sl([y]) and its slope there, into [out]'s first two. */
		private fun sl(y: Double, out: DoubleArray) {
			val turn = PI * y / VARPI
			var s = sin(turn)
			var c = cos(turn)
			// (Each odd multiple's sine and cosine from the last's.)
			val s2 = 2.0 * s * c
			val c2 = 1.0 - 2.0 * s * s
			var value = 0.0
			var slope = 0.0
			for (n in TERMS.indices) {
				value += TERMS[n] * s
				slope += TERMS[n] * (2 * n + 1) * c
				val next = s * c2 + c * s2
				c = c * c2 - s * s2
				s = next
			}
			out[0] = value
			out[1] = slope * PI / VARPI
		}

		/** sl's inverse at [re] + i [im], in the unit disc, into [out]'s first two: z R_F(1 − z², 1 + z², 1), by Carlson's doubling. */
		private fun arcsl(re: Double, im: Double, out: DoubleArray) {
			val sr = re * re - im * im
			val si = 2.0 * re * im
			val v = doubleArrayOf(1.0 - sr, -si, 1.0 + sr, si, 1.0, 0.0)
			val root = DoubleArray(6)
			repeat(26) {
				for (k in 0..2) {
					val size = hypot(v[2 * k], v[2 * k + 1])
					val r = sqrt(maxOf(0.0, (size + v[2 * k]) / 2.0))
					root[2 * k] = r
					root[2 * k + 1] = if (r > 0.0) v[2 * k + 1] / (2.0 * r) else sqrt(size)
				}
				var lr = 0.0
				var li = 0.0
				for (k in 0..2) {
					val m = 2 * ((k + 1) % 3)
					lr += root[2 * k] * root[m] - root[2 * k + 1] * root[m + 1]
					li += root[2 * k] * root[m + 1] + root[2 * k + 1] * root[m]
				}
				for (k in 0..2) { v[2 * k] = (v[2 * k] + lr) / 4.0; v[2 * k + 1] = (v[2 * k + 1] + li) / 4.0 }
			}
			// (All three one now: R_F is that to the −½.)
			val ar = (v[0] + v[2] + v[4]) / 3.0
			val ai = (v[1] + v[3] + v[5]) / 3.0
			val size = hypot(ar, ai)
			val r = sqrt((size + ar) / 2.0)
			val i = ai / (2.0 * r)
			out[0] = (re * r + im * i) / size
			out[1] = (im * r - re * i) / size
		}
	}
}
