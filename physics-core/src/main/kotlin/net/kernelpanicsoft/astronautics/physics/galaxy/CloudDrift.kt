package net.kernelpanicsoft.astronautics.physics.galaxy

import net.kernelpanicsoft.astronautics.physics.galaxy.CloudField.Layer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How a planet's [winds] carry its small clouds over its map ([side] by [sideZ] blocks; [place]: the latitude and longitude
 * at a place on it, from its middle, as its weather is asked for them), a pure function of place and time. A pattern goes
 * with its own place's wind for a round, [LASTS] long; as that round's clouds thin out another's have formed, moved on by
 * the wind as it is by then: so clouds change as they go, and are never drawn out into streaks.
 */
class CloudDrift(private val side: Double, private val sideZ: Double, private val winds: WindField, private val place: (Double, Double) -> Pair<Double, Double>) {
	/**
	 * A round of clouds, its [number]th: the winds that carry it (as they are half way through), and how far from its start
	 * the pattern's taken, so no two are alike. The winds are worked out at corners [ACROSS] to the map, as they're asked for.
	 */
	inner class Round internal constructor(val number: Long) {
		private val middle = (number + 1) * (LASTS / 2)
		private val eddies = winds.eddies(middle)
		private val corners = FloatArray(ACROSS * (DOWN + 1) * 2) { Float.NaN }

		/** How long (seconds) it's been carried at [t], from half way through it: before that, less than none. */
		fun age(t: Double): Double = t - middle

		/** How much of it's to be seen at [t]: none as it starts and ends, all half way. */
		fun much(t: Double): Double = max(0.0, 1.0 - abs(age(t)) / (LASTS / 2))

		/** How far (cells) [layer]'s pattern is taken from its own start, [way] 0 east or 1 south. */
		fun start(layer: Layer, way: Int): Long = Hash.of(number, layer.ordinal.toLong(), way.toLong()) and 0xFFFFF

		/** The wind (blocks of the map a second, east then south) at ([x], [z]) from its middle, into [out]. */
		fun wind(x: Double, z: Double, out: DoubleArray) {
			val a = (x / side + 0.5).let { it - floor(it) } * ACROSS
			val b = (z / sideZ + 0.5).let { it - floor(it) } * DOWN
			val i = floor(a).toInt().coerceAtMost(ACROSS - 1); val j = floor(b).toInt().coerceAtMost(DOWN - 1)
			val u = a - i; val v = b - j
			for (k in 0..1) out[k] = (corner(i, j, k) * (1.0 - u) + corner(i + 1, j, k) * u) * (1.0 - v) + (corner(i, j + 1, k) * (1.0 - u) + corner(i + 1, j + 1, k) * u) * v
		}

		private fun corner(i: Int, j: Int, k: Int): Double {
			val n = (j * ACROSS + i % ACROSS) * 2
			// (Asked for by many threads at once: worked out twice at worst, the same both times.)
			if (corners[n].isNaN() || corners[n + 1].isNaN()) {
				val found = onMap((i.toDouble() / ACROSS - 0.5) * side, (j.toDouble() / DOWN - 0.5) * sideZ, middle, eddies)
				corners[n] = found[0].toFloat(); corners[n + 1] = found[1].toFloat()
			}
			return corners[n + k].toDouble()
		}

		/** The wind at every corner, row after row, east then south, for a picture [ACROSS] by [DOWN] and one more. */
		internal fun all(): FloatArray {
			for (j in 0..DOWN) for (i in 0 until ACROSS) corner(i, j, 0)
			return corners
		}
	}

	private val rounds = ConcurrentHashMap<Long, Round>()

	/** The two rounds there are at [t], the earlier first. */
	fun rounds(t: Double): Array<Round> {
		val first = first(t)
		if (rounds.size > KEPT) rounds.keys.removeIf { it < first - 1 || it > first + 2 }
		return Array(2) { of -> rounds.computeIfAbsent(first + of) { Round(it) } }
	}

	/** The wind both rounds' clouds go by at ([x], [z]) at [t], by how much there is of each, into [out]. */
	fun wind(x: Double, z: Double, t: Double, out: DoubleArray) {
		val (a, b) = rounds(t)
		a.wind(x, z, out)
		val east = out[0]; val south = out[1]
		b.wind(x, z, out)
		val much = b.much(t)
		out[0] = east + (out[0] - east) * much; out[1] = south + (out[1] - south) * much
	}

	/** Both rounds' winds at [t] over all the map, for a shader: four to a corner, the earlier's east and south, then the later's. */
	fun picture(t: Double): FloatArray {
		val (a, b) = rounds(t).map { it.all() }
		return FloatArray(a.size * 2) { n -> (if (n and 2 == 0) a else b)[n / 4 * 2 + (n and 1)] }
	}

	private fun way(x: Double, z: Double): DoubleArray {
		val (latitude, longitude) = place(x, z)
		return doubleArrayOf(cos(latitude) * cos(longitude), sin(latitude), cos(latitude) * sin(longitude))
	}

	/**
	 * The wind at ([x], [z]) in blocks of the map a second: whatever way the map's laid on the globe, that mix of a little
	 * step east on it and one south that goes the wind's way.
	 */
	private fun onMap(x: Double, z: Double, t: Double, eddies: Array<WindField.Eddy>): DoubleArray {
		// (Inward of the map's edges, where a step might be round the other side.)
		val h = side * 1.0e-5
		val cx = x.coerceIn(-side / 2 + 2 * h, side / 2 - 2 * h); val cz = z.coerceIn(-sideZ / 2 + 2 * h, sideZ / 2 - 2 * h)
		val p = way(cx, cz)
		val v = DoubleArray(3)
		winds.wind(p[0], p[1], p[2], t, eddies, v)
		val e0 = way(cx - h, cz); val e1 = way(cx + h, cz)
		val s0 = way(cx, cz - h); val s1 = way(cx, cz + h)
		var ee = 0.0; var ss = 0.0; var es = 0.0; var ve = 0.0; var vs = 0.0
		for (k in 0..2) {
			val e = (e1[k] - e0[k]) / (2 * h); val s = (s1[k] - s0[k]) / (2 * h)
			ee += e * e; ss += s * s; es += e * s; ve += v[k] * e; vs += v[k] * s
		}
		val by = ee * ss - es * es
		if (by <= 1.0e-12 * (ee + ss) * (ee + ss)) return DoubleArray(2)
		val east = (ve * ss - vs * es) / by; val south = (vs * ee - ve * es) / by
		// (No faster than it could be on a map true to size a few times over: by a map's corners a step's hardly any of the globe.)
		val most = FASTEST * side
		val much = sqrt(east * east + south * south)
		val less = if (much > most) most / much else 1.0
		return doubleArrayOf(east * less, south * less)
	}

	companion object {
		/** How long (seconds of play) a round lasts; the next begins half way through it. */
		const val LASTS = 3600.0

		/** How many corners the winds are worked out at, across the map and down it. */
		const val ACROSS = 512
		const val DOWN = 256

		private const val KEPT = 6

		/** The fastest wind there is on a map (its own widths a second). */
		private const val FASTEST = 1.0e-5

		/** The earlier of the two rounds there are at [t]: its number. */
		fun first(t: Double): Long = floor(t / (LASTS / 2)).toLong() - 1
	}
}
