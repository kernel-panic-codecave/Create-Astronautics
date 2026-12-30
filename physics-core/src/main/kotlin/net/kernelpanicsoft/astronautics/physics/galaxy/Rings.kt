package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A giant's rings: flat about [pole], its own axis, from [inner] to [outer] of its radii. How thick they are by how far out ([depth]:
 * how deep, straight through) in bands and gaps from the seed; [bright] ones as Saturn's, others hardly there.
 */
class Rings(val seed: Long, val inner: Double, val outer: Double, val pole: DoubleArray, val bright: Boolean, val icy: Boolean, private val bands: List<Band>) {
	/** A band from [from] to [to] (radii), [depth] deep, uneven by [rough]. */
	class Band(val from: Double, val to: Double, val depth: Double, val rough: Double)

	/** Two ways along their plane, square to each other and to [pole]: a place [round] them is cos of the first and sin of the second, going round as planets turn. */
	val across: DoubleArray
	val along: DoubleArray

	private val waves: List<DoubleArray>

	/** The deepest they are anywhere. */
	val deepest: Double

	init {
		val from = if (abs(pole[0]) < 0.9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 0.0, 1.0)
		val d = (0..2).sumOf { from[it] * pole[it] }
		val u = DoubleArray(3) { from[it] - d * pole[it] }
		val l = sqrt(u.sumOf { it * it })
		across = DoubleArray(3) { u[it] / l }
		along = cross(pole, across)
		val random = SeededRandom(Hash.of(seed, 0x4176L))
		// (Ringlets: waves from wide to fine.)
		waves = List(14) { k -> doubleArrayOf(6.0 * Math.pow(1.55, k.toDouble()) * random.range(0.8, 1.2) * 2.0 * PI, random.range(0.0, 2.0 * PI), Math.pow(0.9, k.toDouble())) }
		deepest = bands.maxOf { it.depth * (1.0 + it.rough) }
	}

	/** How deep they are [out] radii from the middle, straight through; 0 in a gap. */
	fun depth(out: Double): Double {
		var depth = 0.0
		for (band in bands) {
			if (out <= band.from || out >= band.to) continue
			val edge = minOf(1.0, minOf(out - band.from, band.to - out) / minOf(0.004, 0.2 * (band.to - band.from)))
			val uneven = waves.sumOf { it[2] * sin(it[0] * out + it[1]) } / 3.0
			depth = maxOf(depth, band.depth * edge * (1.0 + band.rough * uneven.coerceIn(-1.0, 1.0)))
		}
		return depth
	}

	/** [MANY] depths from [inner] to [outer], each over its share of the way. */
	fun profile(): FloatArray = FloatArray(MANY) { k -> (0 until 4).sumOf { depth(inner + (k + (it + 0.5) / 4) / MANY * (outer - inner)) }.toFloat() / 4f }

	/** [v] along the rings' axes ([across], [pole], [along] the last the other way, right-handed as a level's), and back. */
	fun own(v: DoubleArray): DoubleArray = doubleArrayOf(dot(v, across), dot(v, pole), -dot(v, along))
	fun back(v: DoubleArray): DoubleArray = DoubleArray(3) { v[0] * across[it] + v[1] * pole[it] - v[2] * along[it] }

	companion object {
		const val MANY = 2048

		/** How many giants have bright rings, and of the rest how many faint ones. */
		private const val BRIGHT = 1.0 / 3.0
		private const val FAINT = 0.5

		private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
		private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

		private fun pole(tip: Double, node: Double) = doubleArrayOf(sin(tip) * cos(node), cos(tip), sin(tip) * sin(node))

		/** [body] of [star]'s rings; null if it has none. */
		fun of(star: Star, body: Body): Rings? {
			if (!body.build.giant) return null
			val seed = Hash.of(star.id, body.path.hashCode().toLong(), 0x4149L)
			if (star.id == StarId.HOME) when (body.path) {
				"5" -> return Rings(seed, 1.40, 1.81, pole(Math.toRadians(3.1), 1.0), false, false, listOf(Band(1.40, 1.71, 0.004, 0.3), Band(1.71, 1.81, 0.02, 0.2)))
				"6" -> return Rings(seed, 1.24, 2.27, pole(Math.toRadians(26.7), 0.6), true, true, listOf(Band(1.24, 1.53, 0.10, 0.7), Band(1.53, 1.95, 1.7, 0.5),
					Band(1.95, 2.027, 0.08, 0.6), Band(2.027, 2.211, 0.6, 0.25), Band(2.217, 2.27, 0.5, 0.2)))
				"7" -> return Rings(seed, 1.63, 2.01, pole(Math.toRadians(97.8), 2.0), false, false, listOf(Band(1.637, 1.641, 0.12, 0.0), Band(1.652, 1.656, 0.12, 0.0), Band(1.666, 1.670, 0.12, 0.0),
					Band(1.748, 1.754, 0.15, 0.0), Band(1.786, 1.792, 0.15, 0.0), Band(1.834, 1.837, 0.1, 0.0), Band(1.863, 1.868, 0.12, 0.0), Band(1.90, 1.903, 0.1, 0.0), Band(1.995, 2.006, 0.35, 0.2)))
				"8" -> return Rings(seed, 1.68, 2.55, pole(Math.toRadians(28.3), 4.0), false, false, listOf(Band(1.68, 1.74, 0.006, 0.2), Band(2.145, 2.156, 0.05, 0.1), Band(2.15, 2.31, 0.004, 0.2), Band(2.532, 2.545, 0.07, 0.1)))
			}
			val random = SeededRandom(seed)
			val bright = random.chance(BRIGHT)
			if (!bright && !random.chance(FAINT)) return null
			val pole = pole((abs(random.gaussian()) * 0.45).coerceIn(0.05, 1.8), random.range(0.0, 2.0 * PI))
			val inner = random.range(1.2, 1.6)
			val outer = random.range(inner + 0.45, 2.6)
			// (Ice lasts past where the star lets it; nearer, they're rock.)
			val icy = body.orbit.a > SNOW * sqrt(star.totalLuminosity)
			val bands = ArrayList<Band>()
			if (bright) {
				var at = inner
				while (at < outer - 0.03) {
					val to = minOf(at + random.range(0.06, 0.45), outer)
					val depth = if (random.chance(0.35)) random.range(0.05, 0.25) else random.range(0.4, 2.0)
					bands += Band(at, to, depth, random.range(0.2, 0.7))
					at = to + if (random.chance(0.6)) random.range(0.004, 0.05) else 0.0
				}
			} else repeat(random.nextInt(5) + 2) {
				val at = random.range(inner, outer - 0.03)
				bands += if (random.chance(0.4)) Band(at, minOf(at + random.range(0.05, 0.3), outer), random.range(0.004, 0.012), 0.3) else Band(at, at + random.range(0.004, 0.02), random.range(0.05, 0.3), 0.1)
			}
			return Rings(seed, inner, outer, pole, bright, icy, bands)
		}

		private const val SNOW = 2.7
	}
}

/**
 * [rings]' rocks round a giant of [radius] (true blocks) that pulls by [gm]: in lanes [LANE] blocks wide, each going round at its own
 * orbit's speed, its rocks spread along it, one to each [EACH] blocks where the rings are deepest and fewer as they're less deep. All from
 * the seed; only those asked for reckoned ([near]). None ever leaves its lane or its share of it, so no two meet.
 */
class RingRocks(val rings: Rings, val radius: Double, val gm: Double) {
	/** A rock, [index] its lane and which along it, [out] from the giant's middle, [round] from [Rings.across] at time 0, going round at [rate] (radians a second), [up] off the rings' plane. */
	class Placed(val index: Long, val rock: DebrisField.Rock, val out: Double, val round: Double, val rate: Double, val up: Double)

	val first: Long = floor(rings.inner * radius / LANE).toLong()
	val last: Long = ceil(rings.outer * radius / LANE).toLong()

	fun middle(lane: Long): Double = (lane + 0.5) * LANE
	fun rate(out: Double): Double = sqrt(gm / out) / out

	/** How many shares lane [lane] is in. */
	private fun shares(lane: Long): Long = floor(2.0 * PI * middle(lane) / EACH).toLong()
	private fun start(lane: Long): Double = SeededRandom(Hash.of(rings.seed, lane, 0x1A5EL)).range(0.0, 2.0 * PI)

	/** Rock [index], if there's one. */
	fun rock(index: Long): Placed? {
		val lane = index / MOST
		val share = index % MOST
		if (lane !in first..last || share >= shares(lane)) return null
		val out = middle(lane)
		val random = SeededRandom(Hash.of(rings.seed, index, 0x40CAL))
		// (As thick as the rings are deep there, but never none where there's any.)
		val depth = rings.depth(out / radius)
		if (depth <= 0.0 || random.nextDouble() > sqrt(depth / rings.deepest).coerceAtLeast(0.02)) return null
		val size = DebrisField.size(random).coerceAtMost(BIGGEST)
		val turn = DebrisField.turn(random)
		val rock = DebrisField.Rock(index, DoubleArray(3), size, turn, random.nextLong())
		val aside = maxOf(0.5 * LANE - rock.reach - 1.0, 0.0)
		val on = maxOf(0.5 * EACH - rock.reach - 1.0, 0.0)
		val round = start(lane) + (2.0 * PI * (share + 0.5) + random.range(-on, on) / EACH * 2.0 * PI) / shares(lane)
		return Placed(index, rock, out + random.range(-aside, aside), round, rate(out), (random.gaussian() * THICK).coerceIn(-3.0 * THICK, 3.0 * THICK))
	}

	/** The rocks within [reach] of a place [out] from the middle and [round] at time [t] (radians), [up] off the plane. */
	fun near(out: Double, round: Double, up: Double, reach: Double, t: Double): List<Placed> {
		if (abs(up) > reach + 3.0 * THICK) return emptyList()
		val found = ArrayList<Placed>()
		for (lane in maxOf(first, floor((out - reach) / LANE).toLong())..minOf(last, floor((out + reach) / LANE).toLong())) {
			val middle = middle(lane)
			val shares = shares(lane)
			val each = 2.0 * PI / shares
			val aside = (middle - out).let { sqrt(maxOf(reach * reach - it * it, 0.0)) } / middle
			val at = (round - start(lane) - rate(middle) * t).mod(2.0 * PI)
			for (k in floor((at - aside) / each).toLong()..floor((at + aside) / each).toLong()) rock(lane * MOST + Math.floorMod(k, shares))?.let { found += it }
		}
		return found
	}

	/** Where [placed] is at [t], from the giant's middle (true blocks, the system's axes). */
	fun at(placed: Placed, t: Double): DoubleArray = at(placed.out, placed.round + (placed.rate * t).mod(2.0 * PI), placed.up)

	fun at(out: Double, round: Double, up: Double): DoubleArray {
		val c = out * cos(round); val s = out * sin(round)
		return DoubleArray(3) { c * rings.across[it] + s * rings.along[it] + up * rings.pole[it] }
	}

	companion object {
		const val LANE = 48.0
		const val EACH = 84.0

		/** More than any lane has. */
		const val MOST = 1L shl 32

		/** The biggest that fits its lane however it's turned. */
		const val BIGGEST = 13.0

		/** How far off the plane they are (blocks; a standard deviation). */
		const val THICK = 14.0
	}
}
