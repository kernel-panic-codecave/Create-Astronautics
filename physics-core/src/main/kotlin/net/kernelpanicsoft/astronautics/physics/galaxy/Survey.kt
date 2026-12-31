package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What of a planet's ground has been surveyed from orbit (docs/space.md: Survey satellites): [WIDE] by [HIGH] cells laid over all its ground
 * as its map has it (GuyouMap: x east, z south), each 0 where it hasn't been, or else one more than how finely it has: a level, a
 * pixel of it 2^level blocks, the finest it's been seen at. Not thread safe.
 */
class Survey(val cells: ByteArray = ByteArray(WIDE * HIGH)) {
	/** How finely the ground [u] of the way across its map and [v] down is seen (null: it isn't). */
	fun level(u: Double, v: Double): Int? = cells[index(u, v)].toInt().let { if (it == 0) null else it - 1 }

	/** Whatever [other] has, had here too; whether any of that's news. */
	fun merge(other: Survey): Boolean {
		var news = false
		for (i in cells.indices) {
			val o = other.cells[i]
			if (o.toInt() != 0 && (cells[i].toInt() == 0 || o < cells[i])) { cells[i] = o; news = true }
		}
		return news
	}

	/** How much of the globe's been seen, 0 to 1. */
	fun share(): Double {
		var seen = 0.0
		for ((n, w) in WEIGHTS.withIndex()) if (cells[(n / (WIDE / APART) * WIDE + n % (WIDE / APART)) * APART + MID].toInt() != 0) seen += w
		return seen / WEIGHTS.sum()
	}

	/**
	 * What a craft on [orbit] (from the middle of a body [radius] about, in the orbit's own blocks, [scale] true ones each) passes over from [from]
	 * to [to]: under it as wide as it's high, though no further than its horizon; the body turned [spin] of the time. Whether any of that's news.
	 */
	fun sweep(orbit: Conic, radius: Double, scale: Double, from: Double, to: Double, spin: (Double) -> Double): Boolean {
		if (to <= from) return false
		val r = DoubleArray(3); val v = DoubleArray(3); val on = DoubleArray(2)
		val turning = abs(spin(from + 1.0) - spin(from))
		var news = false
		var t = from
		var steps = 0
		while (true) {
			orbit.at(t, r, v)
			val off = sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2])
			val high = off - radius
			val level = finest(high * scale)
			var reach = CELL
			if (level != null) {
				reach = maxOf(minOf(high / 2 / radius, acos(radius / off)), 0.6 * CELL)
				val p = GlobeChart.toPlanet(r, spin(t))
				val x = -p[0] / off; val y = p[2] / off; val z = p[1] / off
				UNIT.toGround(x, y, z, on)
				if (lay(on[0] / 2 + 0.5, on[1] + 0.5, x, y, z, cos(reach), (level + 1).toByte())) news = true
			}
			if (t >= to || ++steps > MOST_STEPS) return news
			val speed = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
			t = minOf(to, t + reach / 2 / maxOf(speed / off + turning, 1e-12))
		}
	}

	/** Every cell within an angle (its cosine [near]) of a place on the globe ([x], [y], [z], as GuyouMap's), out from its own at ([u], [v]). */
	private fun lay(u: Double, v: Double, x: Double, y: Double, z: Double, near: Double, how: Byte): Boolean = synchronized(QUEUE) {
		var news = false
		fun put(i: Int) { if (cells[i].toInt() == 0 || how < cells[i]) { cells[i] = how; news = true } }
		if (++stamp == 0) { STAMPS.fill(0); stamp = 1 }
		var first = 0; var last = 0
		val start = index(u, v)
		STAMPS[start] = stamp
		QUEUE[last++] = start
		put(start)
		while (first < last) {
			val i = QUEUE[first++]
			for (k in 0 until 4) {
				val j = beside(i % WIDE + (if (k == 0) 1 else if (k == 1) -1 else 0), i / WIDE + (if (k == 2) 1 else if (k == 3) -1 else 0))
				if (STAMPS[j] == stamp) continue
				STAMPS[j] = stamp
				if (WAYS[j * 3].isNaN()) {
					UNIT.toGlobe((j % WIDE + 0.5) / WIDE * 2 - 1, (j / WIDE + 0.5) / HIGH - 0.5, OUT)
					for (n in 0..2) WAYS[j * 3 + n] = OUT[n].toFloat()
				}
				if (WAYS[j * 3] * x + WAYS[j * 3 + 1] * y + WAYS[j * 3 + 2] * z < near) continue
				put(j)
				QUEUE[last++] = j
			}
		}
		news
	}

	companion object {
		const val WIDE = 1024
		const val HIGH = WIDE / 2

		/** How many blocks high a craft is for each of a pixel of what it sees: from 50 000 up, one of 64. */
		const val SHARP = 800.0

		/** The coarsest there's any use in: no better than its globe's own map is, and it's too high to see. */
		const val COARSEST = 12

		/** How finely ground's seen from [high] true blocks over it: its pixel's level (null: too high for any, or it's under it). */
		fun finest(high: Double): Int? = if (high <= 0.0) null else log2(high / SHARP).roundToInt().coerceAtLeast(0).takeIf { it <= COARSEST }

		/** A cell's width round the globe (radians), where it's as big as it's to be; and the most places looked down from in one sweep. */
		private const val CELL = 2 * PI / WIDE
		private const val MOST_STEPS = 400_000

		private val UNIT = GuyouMap(1.0)
		private val OUT = DoubleArray(3)
		/** Each cell's way out on the globe, once it's been wanted. */
		private val WAYS = FloatArray(WIDE * HIGH * 3) { Float.NaN }
		private val STAMPS = IntArray(WIDE * HIGH)
		private val QUEUE = IntArray(WIDE * HIGH)
		private var stamp = 0

		private const val APART = 4
		private const val MID = APART / 2 * WIDE + APART / 2
		/** How much of the globe each fourth cell each way stands for. */
		private val WEIGHTS by lazy {
			DoubleArray(WIDE / APART * (HIGH / APART)) { n ->
				val i = n % (WIDE / APART) * APART + APART / 2; val j = n / (WIDE / APART) * APART + APART / 2
				UNIT.scale((i + 0.5) / WIDE * 2 - 1, (j + 0.5) / HIGH - 0.5).let { 1.0 / (it * it) }
			}
		}

		private fun index(u: Double, v: Double): Int =
			floor(v * HIGH).toInt().coerceIn(0, HIGH - 1) * WIDE + floor(u * WIDE).toInt().coerceIn(0, WIDE - 1)

		/** The cell at ([i], [j]), at most one past an edge: its east and west ones meet, its north and south ones each their own other half, turned round. */
		fun beside(i: Int, j: Int): Int {
			if (j in 0 until HIGH) return j * WIDE + i.mod(WIDE)
			return (if (j < 0) -1 - j else 2 * HIGH - 1 - j) * WIDE + (WIDE + WIDE / 2 - 1 - i).mod(WIDE)
		}
	}
}
