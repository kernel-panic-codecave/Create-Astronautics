package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A planet's clouds (docs/space.md: clouds): what cloud is over a place on its map at a time, in cells some [CELL] blocks
 * across, a pure function of its [seed] and its [weather], so what rains is under cloud, and the ground and orbit see the
 * same ones. Three layers, each blown along by its own wind: low (heaps, sheets where it's overcast, and storms rising
 * through all of it), middle, and high (thin, of ice).
 *
 * Its map is [side] by [sideZ] blocks and wraps both ways; the cells and their patterns fit it whole, so there's no seam.
 */
class CloudField(private val seed: Long, side: Double, sideZ: Double) {
	private val own = Hash.mix(seed)

	/** How many cells the map is across each way (whole patterns of the largest), and how big one is. */
	val across: Long = max(1L, (side / CELL / LARGEST).roundToLong()) * LARGEST
	val down: Long = max(1L, (sideZ / CELL / LARGEST).roundToLong()) * LARGEST
	val cellX: Double = side / across
	val cellZ: Double = sideZ / down

	/** A layer: its base over the sea (blocks), how fast it's blown (cells a second, east and south), and how much of the cloud it has. */
	enum class Layer(val base: Double, val east: Double, val south: Double, val share: Double) {
		LOW(130.0, 0.05, 0.01, 1.0),
		MIDDLE(620.0, 0.11, -0.02, 0.75),
		HIGH(1500.0, 0.2, 0.03, 0.6),
	}

	/** How far [layer]'s pattern has been blown by play time [t], in cells. */
	fun blown(layer: Layer, t: Double): Pair<Double, Double> = (t * layer.east).mod(across.toDouble()) to (t * layer.south).mod(down.toDouble())

	/** How thick (blocks; 0: none) [layer]'s cloud is in its own cell ([i], [j]) (before it's blown), in weather [state]. */
	fun thick(layer: Layer, i: Long, j: Long, state: WeatherField.State): Double {
		val cover = (state.cloud * layer.share).coerceIn(0.0, 1.0)
		if (cover <= 0.0) return 0.0
		val n = pattern(layer, i, j)
		// (Over how much of the sky the pattern's higher than this: as much as there's cloud.)
		val over = n - (1.0 - cover)
		if (over <= 0.0) return 0.0
		return when (layer) {
			Layer.LOW -> {
				// (Taller the farther in from its edge, taller still the more it rains; a storm's towers up to the high cloud.)
				val heap = LEAST + HEAP * min(over / 0.5, 1.0) * (1.0 + 2.0 * state.rain)
				val tower = state.thunder * state.rain * STORM * smooth((over - 0.25) / 0.6)
				floor((heap + tower) / STEP + 1.0) * STEP
			}
			Layer.MIDDLE -> STEP * (1.0 + floor(3.0 * min(over / 0.6, 1.0)))
			Layer.HIGH -> STEP * 0.5
		}
	}

	/**
	 * Every layer's [pattern] in a square of [n] by [n] cells, each [step] cells of the map across and taken as the one in
	 * its middle is, without what's too small to be seen in them, from each layer's own corner ([from]: i then j, a layer after another); three bytes to a cell, as a
	 * shader reads them (0 to 1).
	 */
	fun patterns(from: LongArray, step: Long, n: Int): ByteArray {
		val out = ByteArray(n * n * 3)
		for (layer in Layer.entries) {
			val c = layer.ordinal
			for (y in 0 until n) for (x in 0 until n)
				out[(y * n + x) * 3 + c] = (pattern(layer, from[2 * c] + x * step + step / 2, from[2 * c + 1] + y * step + step / 2, step) * 255.0 + 0.5).toInt().toByte()
		}
		return out
	}

	/** The highest [layer]'s cloud can stand over its base in weather no worse than [state]. */
	fun most(layer: Layer, state: WeatherField.State): Double = when (layer) {
		Layer.LOW -> LEAST + HEAP * (1.0 + 2.0 * state.rain) + state.thunder * state.rain * STORM + STEP
		Layer.MIDDLE -> 4.0 * STEP
		Layer.HIGH -> 0.5 * STEP
	}

	/** [layer]'s pattern in cell ([i], [j]), spread evenly from 0 to 1; seen [step] cells at a time, only what of it's wider than that. */
	fun pattern(layer: Layer, i: Long, j: Long, step: Long = 1L): Double {
		// (What kind of cloud it is there: 0, broad and whole; 1, broken into small ones.)
		val broken = smooth(noise(layer.ordinal * KINDS + 1L, i, j, KIND) / (2.0 * SPREAD) + 0.5)
		var sum = 0.0
		var all = 0.0
		for ((size, whole, puffs) in SIZES[layer.ordinal]) {
			if (size < 2L * step) continue
			val much = whole + (puffs - whole) * broken
			sum += much * noise(layer.ordinal * KINDS + size, i, j, size)
			all += much * much
		}
		// (Normal, near enough, of a known spread; to even by the normal's own share under it.)
		return under(sum / (SPREAD * sqrt(all)))
	}

	/** Gradient noise [size] cells to a cell of its own, wrapping with the map. */
	private fun noise(kind: Long, i: Long, j: Long, size: Long): Double {
		val x = Math.floorMod(i, across); val y = Math.floorMod(j, down)
		val a = x / size; val b = y / size
		val u = (x - a * size + 0.5) / size; val v = (y - b * size + 0.5) / size
		val w = across / size; val h = down / size
		fun corner(p: Long, q: Long, dx: Double, dy: Double): Double {
			val way = (Hash.mix(Hash.mix(Hash.mix(own xor kind) xor (p % w)) xor (q % h)) and WAYS - 1L).toInt()
			return EAST[way] * dx + SOUTH[way] * dy
		}
		val su = u * u * u * (u * (u * 6 - 15) + 10); val sv = v * v * v * (v * (v * 6 - 15) + 10)
		val top = corner(a, b, u, v) * (1 - su) + corner(a + 1, b, u - 1, v) * su
		val low = corner(a, b + 1, u, v - 1) * (1 - su) + corner(a + 1, b + 1, u - 1, v - 1) * su
		return top * (1 - sv) + low * sv
	}

	companion object {
		/** How big a cell is, near enough (blocks): the game's own. */
		const val CELL = 12.0

		/** What cloud heights go up by (blocks): the game's own cloud's thickness. */
		const val STEP = 4.0

		/** The largest pattern (cells): every smaller one a whole part of it. */
		private const val LARGEST = 1024L

		/** How far (cells) it is from one kind of cloud to another. */
		private const val KIND = 512L
		private const val KINDS = 4096L

		/** One of a layer's patterns: how many [cells] across, and how strong where its clouds are [whole], and where they're in small [puffs]. */
		private data class Size(val cells: Long, val whole: Double, val puffs: Double)

		/** Each layer's: banks of cloud and the clearings between (the largest), the clouds in them, and their edges. */
		private val SIZES = arrayOf(
			listOf(Size(1024L, 0.9, 0.7), Size(256L, 1.0, 0.7), Size(64L, 0.8, 0.45), Size(16L, 0.35, 0.8), Size(4L, 0.1, 0.18)),
			listOf(Size(1024L, 1.0, 0.8), Size(256L, 0.8, 0.8), Size(64L, 0.6, 0.3), Size(8L, 0.3, 0.7), Size(4L, 0.1, 0.18)),
			listOf(Size(1024L, 1.0, 1.0), Size(256L, 0.9, 0.7), Size(32L, 0.5, 0.6), Size(4L, 0.12, 0.2)),
		)

		/** The noise's own spread (to be measured: CloudFieldTest). */
		internal const val SPREAD = 0.22

		private const val LEAST = 4.0
		private const val HEAP = 28.0
		private const val STORM = 1300.0

		/** The ways the noise's slopes face. */
		private const val WAYS = 256
		private val EAST = DoubleArray(WAYS) { cos(2.0 * Math.PI * it / WAYS) }
		private val SOUTH = DoubleArray(WAYS) { sin(2.0 * Math.PI * it / WAYS) }

		private fun smooth(x: Double): Double = x.coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }

		/** The share of a normal spread under [x] (a logistic's, to a hundredth). */
		private fun under(x: Double): Double = 1.0 / (1.0 + exp(-1.702 * x))
	}
}
