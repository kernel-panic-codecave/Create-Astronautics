package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A planet's winds (docs/space.md: weather by region), and where they've brought its air from: a weather simulation that
 * can be asked for any moment by itself, a pure function of its [seed]. The trades and the polar winds blow west, the jets
 * of the middle latitudes east, in waves; lows and highs come, are carried along and go, turning the way they do in their
 * half of the globe. Air's followed back through them ([from]): what cloud it had is wound up, drawn out and folded as real
 * air's is, with nothing to be kept, sent or caught up on.
 *
 * Ways out are unit vectors, y north, longitude from x toward z (east). Winds are in radians round the planet a second, so
 * a small world's are as fast against its size as a large one's.
 */
class WindField(private val seed: Long) {
	/** A low or a high: its middle (its way out), over how far its winds fall away (radians), and how fast it turns at its middle (radians a second; over zero, as a clock's hands don't). */
	class Eddy(val x: Double, val y: Double, val z: Double, val wide: Double, val turns: Double)

	private class Moment(val t: Double, val eddies: Array<Eddy>)

	private val moments = arrayOfNulls<Moment>(MOMENTS)

	/** The lows and highs there are at [t]. */
	fun eddies(t: Double): Array<Eddy> {
		val slot = floor(t / HELD).toLong().mod(MOMENTS)
		moments[slot]?.let { if (it.t == t) return it.eddies }
		val all = ArrayList<Eddy>()
		for ((which, kind) in KINDS.withIndex()) for (k in 0 until kind.many) {
			val since = t / kind.lasts + k * GOLDEN
			val born = floor(since)
			val age = since - born
			var h = Hash.of(seed, 64L * (which + 1) + k, born.toLong())
			fun next(): Double { h = Hash.mix(h); return (h ushr 11) * (1.0 / (1L shl 53)) }
			val half = if (k and 1 == 0) 1.0 else -1.0
			val latitude = half * (kind.from + (kind.to - kind.from) * next() + kind.climbs * (age - 0.5))
			val longitude = 2.0 * PI * next() + kind.drifts * kind.lasts * age
			val wide = kind.wide * (0.7 + 0.6 * next())
			val much = smooth(age / 0.3) * smooth((1.0 - age) / 0.3) * (0.6 + 0.8 * next())
			all += Eddy(cos(latitude) * cos(longitude), sin(latitude), cos(latitude) * sin(longitude), wide, half * kind.turns * much)
		}
		return all.toTypedArray().also { moments[slot] = Moment(t, it) }
	}

	/** The wind at ([x], [y], [z]) among [eddies] at [t], along the same axes, into [out]. */
	fun wind(x: Double, y: Double, z: Double, t: Double, eddies: Array<Eddy>, out: DoubleArray) {
		val across = sqrt(x * x + z * z)
		val latitude = atan2(y, across)
		val north = abs(latitude)
		// (The jets' waves: the wind goes round them, stronger where it's strongest.)
		val jet = exp(-((north - JET_AT) / JET_WIDE).let { it * it })
		var east = JET * jet - TRADES * exp(-(north / TRADES_WIDE).let { it * it }) - POLAR * exp(-((north - POLAR_AT) / POLAR_WIDE).let { it * it })
		var up = 0.0
		val longitude = atan2(z, x)
		for ((waves, much, drifts) in WAVES) {
			val s = waves * (longitude - drifts * t) + if (latitude < 0.0) 2.0 else 0.0
			val sign = if (latitude < 0.0) -1.0 else 1.0
			east += sign * much * sin(s) * jet * 2.0 * (north - JET_AT) / (JET_WIDE * JET_WIDE) * sign
			up += much * waves * cos(s) * jet / maxOf(across, 0.2)
		}
		// (None round the poles themselves, where there's no east.)
		val much = minOf(across / 0.25, 1.0) / maxOf(across, 1.0e-9)
		east *= much; up *= much
		var vx = -z * east - y * x * up
		var vy = across * across * up
		var vz = x * east - y * z * up
		for (eddy in eddies) {
			val near = x * eddy.x + y * eddy.y + z * eddy.z
			val off = (2.0 - 2.0 * near) / (eddy.wide * eddy.wide)
			if (off > 7.0) continue
			val turns = eddy.turns * exp(-off)
			vx += turns * (y * eddy.z - z * eddy.y)
			vy += turns * (z * eddy.x - x * eddy.z)
			vz += turns * (x * eddy.y - y * eddy.x)
		}
		out[0] = vx; out[1] = vy; out[2] = vz
	}

	/** Where the air at a corner of the grid came from: at the start of its [time]'s going round ([far]), and a little before ([near]). */
	private class Traced(val key: Long, val far: DoubleArray, val near: DoubleArray)

	private val traced = arrayOfNulls<Traced>(TRACED)

	/** The air at corner ([i], [j]) of [face] at [key] (in [HELD]s), followed back [steps] of them. */
	private fun trace(face: Int, i: Int, j: Int, key: Long, steps: Int): Traced {
		val id = ((key * (LONGEST + 1) + steps) * 6 + face) * (GRID + 1) * (GRID + 1) + j * (GRID + 1) + i
		val slot = (Hash.mix(id) and TRACED - 1L).toInt()
		traced[slot]?.let { if (it.key == id) return it }
		val p = DoubleArray(3)
		out(face, 2.0 * i / GRID - 1.0, 2.0 * j / GRID - 1.0, p)
		val v = DoubleArray(3)
		var near = p.copyOf()
		// (Half a step on for its wind: each step's by the wind half way.)
		for (n in 0 until steps) {
			val t = (key - n - 0.5) * HELD
			val eddies = eddies(t)
			wind(p[0], p[1], p[2], t, eddies, v)
			val x = p[0] - v[0] * HELD / 2; val y = p[1] - v[1] * HELD / 2; val z = p[2] - v[2] * HELD / 2
			val by = 1.0 / sqrt(x * x + y * y + z * z)
			wind(x * by, y * by, z * by, t, eddies, v)
			for (k in 0..2) p[k] -= v[k] * HELD
			normalise(p)
			if (n == NEAR - 1) near = p.copyOf()
		}
		if (steps < NEAR) near = p.copyOf()
		return Traced(id, p, near).also { traced[slot] = it }
	}

	/**
	 * Where the air at ([x], [y], [z]) at [t] was [of] a going round before (0 or 1: two, one half way through as the other
	 * starts afresh), into [far] (as it started) and [near] (at most [NEAR] steps ago); which one it is, returned, and how
	 * much of it's to be seen, into [much]: none as it starts and ends.
	 */
	fun from(x: Double, y: Double, z: Double, t: Double, of: Int, far: DoubleArray, near: DoubleArray, much: DoubleArray): Long {
		val held = t / HELD
		val key = floor(held).toLong()
		val between = held - key
		val round = Math.floorDiv(key + of * ROUND / 2, ROUND.toLong())
		val since = (key + of * ROUND / 2 - round * ROUND).toInt()
		much[0] = 1.0 - abs(2.0 * (since + between) / ROUND - 1.0)
		// (On its face of a cube, between four corners there and two moments.)
		val a = if (abs(x) >= abs(y) && abs(x) >= abs(z)) 0 else if (abs(y) >= abs(z)) 1 else 2
		val n = if (a == 0) x else if (a == 1) y else z
		val p = if (a == 0) y else if (a == 1) z else x
		val q = if (a == 0) z else if (a == 1) x else y
		val face = 2 * a + if (n >= 0.0) 0 else 1
		val u = (atan2(p, abs(n)) * 4.0 / PI + 1.0) * 0.5 * GRID
		val v = (atan2(q, abs(n)) * 4.0 / PI + 1.0) * 0.5 * GRID
		val i = floor(u).toInt().coerceIn(0, GRID - 1); val j = floor(v).toInt().coerceIn(0, GRID - 1)
		far.fill(0.0); near.fill(0.0)
		for (later in 0..1) for (dj in 0..1) for (di in 0..1) {
			val by = (if (later == 1) between else 1.0 - between) * (if (di == 1) u - i else 1.0 - u + i) * (if (dj == 1) v - j else 1.0 - v + j)
			if (by <= 0.0) continue
			val was = trace(face, i + di, j + dj, key + later, since + later + BEFORE)
			for (k in 0..2) { far[k] += by * was.far[k]; near[k] += by * was.near[k] }
		}
		normalise(far); normalise(near)
		return round * 2 + of
	}

	private companion object {
		/** How long (seconds of play) a step of following air back is, and between the moments it's followed from. */
		const val HELD = 1200.0

		/** How many of those a going round is, how many it's been already as it begins, and the most. */
		const val ROUND = 20
		const val BEFORE = 6
		const val LONGEST = ROUND + BEFORE + 1

		/** How many steps back the smaller clouds are followed: farther, and they'd be drawn out into nothing. */
		const val NEAR = 5

		/** How many corners a cube's face has a side; how many are kept (a power of two), and how many moments' eddies. */
		const val GRID = 64
		const val TRACED = 1 shl 18
		const val MOMENTS = 64

		/** One kind of eddy: how [many] there are at once, how long each [lasts] (seconds), the latitudes it starts [from] and [to], how far on it [climbs] and how fast it [drifts] east (radians, a second), how [wide] it is and how fast it [turns]. */
		class Kind(val many: Int, val lasts: Double, val from: Double, val to: Double, val climbs: Double, val drifts: Double, val wide: Double, val turns: Double)

		val KINDS = listOf(
			// (Lows; highs; and small ones of either among them.)
			Kind(24, 42_000.0, 0.58, 1.08, 0.16, 1.0e-5, 0.125, 3.0e-4),
			Kind(10, 60_000.0, 0.40, 0.62, 0.0, 0.5e-5, 0.30, -0.9e-4),
			Kind(28, 24_000.0, 0.15, 1.2, 0.0, 0.4e-5, 0.06, 2.6e-4),
			Kind(28, 24_000.0, 0.15, 1.2, 0.0, 0.4e-5, 0.07, -2.0e-4),
		)
		const val GOLDEN = 0.6180339887

		/** The winds round the globe (radians a second at the equator's size): the jets', where and how wide; the trades'; the poles'. */
		const val JET = 1.5e-5
		const val JET_AT = 0.78
		const val JET_WIDE = 0.24
		const val TRADES = 0.8e-5
		const val TRADES_WIDE = 0.32
		const val POLAR = 0.5e-5
		const val POLAR_AT = 1.3
		const val POLAR_WIDE = 0.17

		/** The jets' waves: how many round, how strong, and how fast they go east. */
		val WAVES = listOf(Triple(5, 1.3e-6, 0.3e-5), Triple(3, 1.2e-6, 0.15e-5))

		fun smooth(x: Double): Double = x.coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }

		fun normalise(v: DoubleArray) {
			val by = 1.0 / sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
			v[0] *= by; v[1] *= by; v[2] *= by
		}

		/** The way out of a cube's [face] at ([p], [q]), −1 to 1 across it either way. */
		fun out(face: Int, p: Double, q: Double, out: DoubleArray) {
			val a = face shr 1
			val u = tan(p * PI / 4.0); val v = tan(q * PI / 4.0)
			val by = 1.0 / sqrt(1.0 + u * u + v * v)
			out[a] = if (face and 1 == 0) by else -by
			out[(a + 1) % 3] = u * by
			out[(a + 2) % 3] = v * by
		}
	}
}
