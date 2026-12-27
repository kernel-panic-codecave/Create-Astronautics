package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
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
 * same ones. Three layers, blown along by the planet's winds ([drift]; none: they stand still), the higher the faster: low (heaps, sheets where it's overcast, and storms rising
 * through all of it), middle, and high (thin, of ice).
 *
 * Its map is [side] by [sideZ] blocks and wraps both ways; the cells and their patterns fit it whole, so there's no seam.
 */
class CloudField(private val seed: Long, side: Double, sideZ: Double, val drift: CloudDrift? = null) {
	private val own = Hash.mix(seed)

	/** How many cells the map is across each way (whole patterns of the largest), and how big one is. */
	val across: Long = max(1L, (side / CELL / LARGEST).roundToLong()) * LARGEST
	val down: Long = max(1L, (sideZ / CELL / LARGEST).roundToLong()) * LARGEST
	val cellX: Double = side / across
	val cellZ: Double = sideZ / down

	/** A layer: its base over the sea (blocks), how much of the wind it goes with (the ground holds back what's near it), and how much of the cloud it has. */
	enum class Layer(val base: Double, val blown: Double, val share: Double) {
		LOW(130.0, 0.4, 1.0),
		MIDDLE(620.0, 0.7, 0.75),
		HIGH(1500.0, 1.0, 0.6),
	}

	/** How fast every layer goes at ([x], [z]) (blocks from the map's middle) at [t], in cells a second, into [out]: a layer after another, east then south. */
	fun blown(x: Double, z: Double, t: Double, out: DoubleArray) {
		if (drift == null) return out.fill(0.0)
		drift.wind(x, z, t, out)
		val east = out[0] / cellX; val south = out[1] / cellZ
		for (layer in Layer.entries) { out[2 * layer.ordinal] = east * layer.blown; out[2 * layer.ordinal + 1] = south * layer.blown }
	}

	/** How thick (blocks; 0: none) [layer]'s cloud is in the pattern's cell ([i], [j]) (before it's blown), in weather [state]. */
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
				// (By the broad shapes alone: one mass, steep at its sides and flat over, billowing a little; not a pillar to each cell.)
				val mass = state.thunder * state.rain * smooth((under(bell(layer, i + 0.5, j + 0.5, 1L, BROAD)) - MASSED) / WALLED)
				val tower = mass * (STORM + BILLOW * over)
				floor((heap + tower) / STEP + 1.0) * STEP
			}
			Layer.MIDDLE -> STEP * (1.0 + floor(3.0 * min(over / 0.6, 1.0)))
			Layer.HIGH -> STEP * 0.5
		}
	}

	/**
	 * Every layer's pattern as the winds have it at [t], in a square of [n] by [n] cells, each [step] cells of the map across
	 * and taken as its middle is, without what's too small to be seen in them, from each layer's own corner ([from]: cells of
	 * the map from its west and north edges, a layer after another); a byte each to a cell, as a shader reads them (0 to 1), and a fourth, of
	 * the low one's broad shapes alone, which a storm stands by.
	 */
	fun patterns(from: DoubleArray, step: Long, n: Int, t: Double): ByteArray {
		val out = ByteArray(n * n * 4)
		val rounds = drift?.rounds(t)
		val wind = DoubleArray(2)
		for (layer in Layer.entries) {
			val c = layer.ordinal
			for (y in 0 until n) for (x in 0 until n) {
				val i = from[2 * c] + (x + 0.5) * step; val j = from[2 * c + 1] + (y + 0.5) * step
				out[(y * n + x) * 4 + c] = (at(layer, i, j, step, t, rounds, wind) * 255.0 + 0.5).toInt().toByte()
				if (layer == Layer.LOW) out[(y * n + x) * 4 + 3] = (at(layer, i, j, step, t, rounds, wind, BROAD) * 255.0 + 0.5).toInt().toByte()
			}
		}
		return out
	}

	/** [layer]'s pattern as the winds have it at [t], [x] and [y] cells from the map's west and north edges (as [pattern]). */
	fun at(layer: Layer, x: Double, y: Double, t: Double, step: Long = 1L): Double = at(layer, x, y, step, t, drift?.rounds(t), DoubleArray(2))

	private fun at(layer: Layer, x: Double, y: Double, step: Long, t: Double, rounds: Array<CloudDrift.Round>?, wind: DoubleArray, least: Long = 1L): Double {
		if (rounds == null) return under(bell(layer, x, y, step, least))
		var sum = 0.0
		var all = 0.0
		for (round in rounds) {
			val much = round.much(t)
			if (much <= 0.0) continue
			round.wind((x - across / 2) * cellX, (y - down / 2) * cellZ, wind)
			val gone = round.age(t) * layer.blown
			sum += much * bell(layer, x - wind[0] * gone / cellX + round.start(layer, 0), y - wind[1] * gone / cellZ + round.start(layer, 1), step, least)
			all += much * much
		}
		// (Two bells' mix, as wide as one.)
		return under(sum / sqrt(all))
	}

	/** The highest [layer]'s cloud can stand over its base in weather no worse than [state]. */
	fun most(layer: Layer, state: WeatherField.State): Double = when (layer) {
		Layer.LOW -> LEAST + HEAP * (1.0 + 2.0 * state.rain) + state.thunder * state.rain * (STORM + BILLOW) + STEP
		Layer.MIDDLE -> 4.0 * STEP
		Layer.HIGH -> 0.5 * STEP
	}

	/** [layer]'s pattern in cell ([i], [j]), spread evenly from 0 to 1; seen [step] cells at a time, only what of it's wider than that. */
	fun pattern(layer: Layer, i: Long, j: Long, step: Long = 1L): Double = under(bell(layer, i + 0.5, j + 0.5, step))

	/** The low layer's [pattern] by its broad shapes alone, as a storm stands by. */
	fun broad(i: Long, j: Long, step: Long = 1L): Double = under(bell(Layer.LOW, i + 0.5, j + 0.5, step, BROAD))

	/** [pattern] at ([i], [j]), anywhere in its cells, before it's spread evenly: as a bell is, one wide; of its shapes [least] cells across or more. */
	private fun bell(layer: Layer, i: Double, j: Double, step: Long, least: Long = 1L): Double {
		// (What kind of cloud it is there: 0, broad and whole; 1, broken into small ones.)
		val broken = smooth(noise(layer.ordinal * KINDS + 1L, i, j, KIND) / (2.0 * SPREAD) + 0.5)
		var sum = 0.0
		var all = 0.0
		for ((size, whole, puffs) in SIZES[layer.ordinal]) {
			if (size < 2L * step || size < least) continue
			val much = whole + (puffs - whole) * broken
			sum += much * noise(layer.ordinal * KINDS + size, i, j, size)
			all += much * much
		}
		// (Normal, near enough, of a known spread; to even by the normal's own share under it.)
		return sum / (SPREAD * sqrt(all))
	}

	/** Gradient noise [size] cells to a cell of its own, wrapping with the map. */
	private fun noise(kind: Long, i: Double, j: Double, size: Long): Double {
		val x = i / size; val y = j / size
		val left = floor(x); val over = floor(y)
		val u = x - left; val v = y - over
		val a = left.toLong(); val b = over.toLong()
		val w = across / size; val h = down / size
		fun corner(p: Long, q: Long, dx: Double, dy: Double): Double {
			val way = (Hash.mix(Hash.mix(Hash.mix(own xor kind) xor p.mod(w)) xor q.mod(h)) and WAYS - 1L).toInt()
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

		/** How much higher (blocks) a storm's top is where its pattern's highest. */
		private const val BILLOW = 80.0

		/** What's a broad shape (cells across, or more); the share of a storm's sky under its masses' sides; and how much of the pattern those take. */
		private const val BROAD = 64L
		private const val MASSED = 0.5
		private const val WALLED = 0.12

		/** The ways the noise's slopes face. */
		private const val WAYS = 256
		private val EAST = DoubleArray(WAYS) { cos(2.0 * PI * it / WAYS) }
		private val SOUTH = DoubleArray(WAYS) { sin(2.0 * PI * it / WAYS) }

		private fun smooth(x: Double): Double = x.coerceIn(0.0, 1.0).let { it * it * (3.0 - 2.0 * it) }

		/** The share of a normal spread under [x] (a logistic's, to a hundredth). */
		private fun under(x: Double): Double = 1.0 / (1.0 + exp(-1.702 * x))
	}
}
