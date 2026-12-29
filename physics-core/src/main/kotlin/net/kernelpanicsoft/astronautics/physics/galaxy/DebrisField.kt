package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rocks in a flat ring round a middle, from [inner] to [outer] blocks of it, all from its [seed]: a wormhole's mouth's
 * debris ([Wormholes.debris]). Its plane leans by [tip] toward [node]; one rock for each [room] square blocks of it, or so.
 *
 * The whole ring turns as one ([rate]), so no two rocks ever meet: a rock's rail is a circle about [axis], and it keeps
 * the same side to the middle as it goes.
 */
class DebrisField(val seed: Long, val inner: Double, val outer: Double, tip: Double, node: Double, val icy: Boolean, room: Double = ROOM) {
	/** What the ring turns about (a unit vector). */
	val axis: DoubleArray = doubleArrayOf(sin(tip) * cos(node), cos(tip), sin(tip) * sin(node))

	/** How fast it turns (radians a second): its outermost rocks at [SPEED]. */
	val rate: Double = SPEED / outer

	/** Its rocks, where they are with the ring not turned. */
	val rocks: List<Rock> = ArrayList<Rock>().also { rocks ->
		val random = SeededRandom(Hash.of(seed, 0x0DEBL))
		// (Two ways along the ring's plane, each square to the axis and the other.)
		val u = doubleArrayOf(cos(tip) * cos(node), -sin(tip), cos(tip) * sin(node))
		val w = doubleArrayOf(-sin(node), 0.0, cos(node))
		val count = (PI * (outer * outer - inner * inner) / room).roundToInt().coerceIn(LEAST, MOST)
		repeat(count) {
			// (Many small, few big: a power law's, between the two.)
			val small = SMALLEST.pow(1.0 - STEEP)
			val radius = (small + random.nextDouble() * (BIGGEST.pow(1.0 - STEEP) - small)).pow(1.0 / (1.0 - STEEP))
			for (attempt in 0 until TRIES) {
				val out = sqrt(random.range(inner * inner, outer * outer))
				val round = random.range(0.0, 2.0 * PI)
				val up = (random.gaussian() * THICK * inner).coerceIn(-3.0 * THICK * inner, 3.0 * THICK * inner)
				val at = DoubleArray(3) { out * (cos(round) * u[it] + sin(round) * w[it]) + up * axis[it] }
				if (rocks.any { other -> apart(at, other.at) < 1.3 * (radius + other.radius) + GAP }) continue
				rocks += Rock(rocks.size, at, radius, turn(random), random.nextLong())
				break
			}
		}
	}

	private fun apart(a: DoubleArray, b: DoubleArray): Double = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })

	/** Any way round, evenly (a quaternion: x, y, z, w). */
	private fun turn(random: SeededRandom): DoubleArray {
		val a = random.nextDouble()
		val b = random.range(0.0, 2.0 * PI)
		val c = random.range(0.0, 2.0 * PI)
		return doubleArrayOf(sqrt(1.0 - a) * sin(b), sqrt(1.0 - a) * cos(b), sqrt(a) * sin(c), sqrt(a) * cos(c))
	}

	/**
	 * A lump of rock, its [index] in its field: its middle [at] from the field's, some [radius] blocks across half of it,
	 * its blocks' axes turned by [turn] (a quaternion: x, y, z, w). What it's made of is by its [seed] ([material]).
	 */
	class Rock(val index: Int, val at: DoubleArray, val radius: Double, val turn: DoubleArray, val seed: Long) {
		private val axes: DoubleArray
		private val waves: Array<DoubleArray>
		private val ored: Boolean

		init {
			val random = SeededRandom(seed)
			axes = DoubleArray(3) { radius * random.range(0.68, 1.0) }
			// (Its lumps and hollows: a few waves over the way out from its middle, the same all along it, so it's one piece.)
			waves = Array(WAVES) {
				val k = random.range(1.5, 4.5)
				DoubleArray(5).also { w ->
					val n = DoubleArray(3) { random.gaussian() }
					val length = sqrt(n.sumOf { it * it }).coerceAtLeast(1e-6)
					for (i in 0..2) w[i] = k * n[i] / length
					w[3] = random.range(0.0, 2.0 * PI)
					w[4] = random.range(0.04, 0.16)
				}
			}
			ored = radius > 3.0 && random.nextDouble() < ORED
		}

		/** No block of it's farther than this from its middle along any of its axes. */
		val reach: Int = ceil(radius * (1.0 + WAVES * 0.16)).toInt()

		/** What there is of it at ([x], [y], [z]) from its middle, along its blocks' axes: [NONE], [MAIN], [OTHER], [CORE] or [ORE]. */
		fun material(x: Double, y: Double, z: Double): Int {
			val out = sqrt(x * x + y * y + z * z)
			if (out < 0.5) return if (radius > 5.0) CORE else MAIN
			var surface = 1.0
			for (w in waves) surface += w[4] * sin((w[0] * x + w[1] * y + w[2] * z) / out + w[3])
			val depth = sqrt((x / axes[0]).pow(2) + (y / axes[1]).pow(2) + (z / axes[2]).pow(2)) / surface
			if (depth > 1.0) return NONE
			val here = Hash.of(seed, x.roundToInt().toLong(), y.roundToInt().toLong(), z.roundToInt().toLong())
			if (ored && (here and 0xFF) < 14) return ORE
			if (radius > 5.0 && depth < 0.55) return CORE
			// (Its other rock in patches, not blocks here and there.)
			val patch = sin(0.55 * x + waves[0][3]) + sin(0.6 * y + waves[1][3]) + sin(0.5 * z + waves[2][3])
			return if (patch > 0.9) OTHER else MAIN
		}

		/** Its blocks, all joined to the one in its middle: each called with its place and what it is. */
		fun blocks(each: (x: Int, y: Int, z: Int, material: Int) -> Unit) {
			val wide = 2 * reach + 3
			val seen = BooleanArray(wide * wide * wide)
			fun index(x: Int, y: Int, z: Int) = ((x + reach + 1) * wide + y + reach + 1) * wide + z + reach + 1
			val queue = ArrayDeque<IntArray>()
			seen[index(0, 0, 0)] = true
			queue += intArrayOf(0, 0, 0)
			while (queue.isNotEmpty()) {
				val (x, y, z) = queue.removeFirst()
				val what = material(x.toDouble(), y.toDouble(), z.toDouble())
				if (what == NONE) continue
				each(x, y, z, what)
				for (side in SIDES) {
					val (i, j, k) = intArrayOf(x + side[0], y + side[1], z + side[2])
					if (maxOf(abs(i), abs(j), abs(k)) > reach + 1) continue
					val n = index(i, j, k)
					if (seen[n]) continue
					seen[n] = true
					queue += intArrayOf(i, j, k)
				}
			}
		}
	}

	companion object {
		const val NONE = 0
		const val MAIN = 1
		const val OTHER = 2
		const val CORE = 3
		const val ORE = 4

		/** The square blocks of ring to a rock, and how many rocks there are at the least and most. */
		const val ROOM = 4000.0
		private const val LEAST = 50
		private const val MOST = 400

		/** Rocks' radii (blocks), and how steeply there are fewer of the bigger. */
		const val SMALLEST = 1.6
		const val BIGGEST = 14.0
		private const val STEEP = 2.3

		/** How fast the outermost go (blocks a second). */
		private const val SPEED = 0.8

		/** How thick the ring is (a standard deviation), in its inner radii. */
		private const val THICK = 0.09

		/** The least space between two rocks (blocks), and how often a place is looked for. */
		private const val GAP = 2.0
		private const val TRIES = 8

		private const val WAVES = 4

		/** How many of the bigger rocks have ore in them. */
		private const val ORED = 0.4

		private val SIDES = arrayOf(intArrayOf(1, 0, 0), intArrayOf(-1, 0, 0), intArrayOf(0, 1, 0), intArrayOf(0, -1, 0), intArrayOf(0, 0, 1), intArrayOf(0, 0, -1))
	}
}
