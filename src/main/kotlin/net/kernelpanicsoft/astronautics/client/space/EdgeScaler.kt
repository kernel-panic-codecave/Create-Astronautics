package net.kernelpanicsoft.astronautics.client.space

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pixel art scaled up with its edges smoothed, after the xBR family of scalers (Hyllian's xBR; the line shapes and
 * the care for lone texels that xBRZ added): written for the globes' maps (Globes), an opaque image whose reads wrap
 * round both ways (a planet's map is a torus), [SCALE] times bigger, each cell kept crisp where no edge crosses it.
 *
 * First each texel's four corners are weighed ([wants]): at its bottom right, say (F to its right, H below, I
 * diagonally), whether colour runs on more smoothly along "/" (F to H, and the pairs beside them) than along "\" (E to I,
 * and theirs); if so, and E differs from both F and H, an edge passes E's corner, and strongly if "/" is much the
 * smoother. Then each corner wanted is cut toward the edge's colour (F's or H's, whichever is nearer E's): along a line
 * at 45° through the middles of E's two sides there, or a shallower or steeper one where the edge runs on that way past
 * a further texel, or both; or, where a weak edge meets another at a neighbouring corner of E (a lone texel, an eye),
 * only the corner itself rounded off. Each output texel takes the edge's colour by how much of it lies beyond the line.
 */
object EdgeScaler {
	/** How many times bigger each side comes out. */
	const val SCALE = 4

	/** Colours nearer than this (in [distance]'s units, 0 to about 255) are taken for the same. */
	private const val SAME = 30.0

	/** How much more a corner's own diagonal counts, against the pairs beside it, in weighing which way colour runs. */
	private const val CENTRE = 4.0

	/** How many times more smoothly one diagonal must run than the other for its edge to be strong. */
	private const val STRONG = 3.6

	/** How many times further apart a line's colours must be one way than the other for it to run shallow or steep. */
	private const val STEEP = 2.4

	/** A corner's cuts, each a half-plane over the texel (u, v from 0 to 1, the corner at (1, 1)): what lies beyond. */
	private enum class Cut(val beyond: (Double, Double) -> Boolean) {
		DIAGONAL({ u, v -> u + v >= 1.5 }),
		SHALLOW({ u, v -> u / 2 + v >= 1.0 }),
		STEEP({ u, v -> u + v / 2 >= 1.0 }),
		BOTH({ u, v -> u / 2 + v >= 1.0 || u + v / 2 >= 1.0 }),
		CORNER({ u, v -> u + v >= 5.0 / 3.0 });

		/** How much of each output texel (a, b) in the corner's frame lies beyond, from 16 points over it. */
		val cover: Array<DoubleArray> = Array(SCALE) { b ->
			DoubleArray(SCALE) { a ->
				var n = 0
				for (j in 0 until 4) for (i in 0 until 4) if (beyond((a + (i + 0.5) / 4) / SCALE, (b + (j + 0.5) / 4) / SCALE)) n++
				n / 16.0
			}
		}
	}

	/** [pixels] ([width] by [height], 0xRRGGBB in the low bytes) scaled up [SCALE] times, read round both ways. */
	fun scale(pixels: IntArray, width: Int, height: Int): IntArray {
		fun at(x: Int, y: Int): Int = pixels[Math.floorMod(y, height) * width + Math.floorMod(x, width)]
		// (A texel's corners by turn: 0 its bottom right, 1 bottom left, 2 top left, 3 top right. In turn t's frame,
		// (dx, dy) is (rx, ry) on the image, so its own bottom right is that corner; its top right is turn t + 3's and
		// its bottom left turn t + 1's.)
		fun rx(turn: Int, dx: Int, dy: Int) = when (turn) { 0 -> dx; 1 -> -dy; 2 -> -dx; else -> dy }
		fun ry(turn: Int, dx: Int, dy: Int) = when (turn) { 0 -> dy; 1 -> dx; 2 -> -dy; else -> -dx }
		val wants = ByteArray(width * height * 4)
		for (y in 0 until height) for (x in 0 until width) for (turn in 0 until 4) {
			fun p(dx: Int, dy: Int) = at(x + rx(turn, dx, dy), y + ry(turn, dx, dy))
			wants[(y * width + x) * 4 + turn] = want(p(0, 0), p(1, 0), p(0, 1), p(1, 1), p(-1, 1), p(1, -1),
				p(-1, 0), p(0, -1), p(0, 2), p(2, 0), p(1, 2), p(2, 1))
		}
		val outWidth = width * SCALE
		val out = IntArray(outWidth * height * SCALE)
		for (y in 0 until height) for (x in 0 until width) {
			val e = at(x, y)
			for (j in 0 until SCALE) for (i in 0 until SCALE) out[(y * SCALE + j) * outWidth + x * SCALE + i] = e
			val own = (y * width + x) * 4
			for (turn in 0 until 4) {
				val want = wants[own + turn].toInt()
				if (want == 0) continue
				fun p(dx: Int, dy: Int) = at(x + rx(turn, dx, dy), y + ry(turn, dx, dy))
				val b = p(0, -1); val c = p(1, -1); val d = p(-1, 0); val f = p(1, 0)
				val g = p(-1, 1); val h = p(0, 1); val i = p(1, 1)
				fun same(m: Int, n: Int) = distance(m, n) < SAME
				// (A weak edge meeting another at a neighbouring corner, but not round a right angle of E's own colour;
				// or E alone in a corner of an L of one other colour: only the corner's rounded.)
				val alone = want == 1 && (
					(wants[own + (turn + 3) % 4] != 0.toByte() && !same(e, g)) ||
						(wants[own + (turn + 1) % 4] != 0.toByte() && !same(e, c)) ||
						(!same(e, i) && same(g, h) && same(h, i) && same(i, f) && same(f, c)))
				val edge = if (distance(e, f) <= distance(e, h)) f else h
				val cut = if (alone) Cut.CORNER else {
					val fg = distance(f, g)
					val hc = distance(h, c)
					val shallow = STEEP * fg <= hc && e != g && d != g
					val steep = STEEP * hc <= fg && e != c && b != c
					when {
						shallow && steep -> Cut.BOTH
						shallow -> Cut.SHALLOW
						steep -> Cut.STEEP
						else -> Cut.DIAGONAL
					}
				}
				for (fb in 0 until SCALE) for (fa in 0 until SCALE) {
					val cover = cut.cover[fb][fa]
					if (cover <= 0.0) continue
					// (The frame's output texel (fa, fb) on the image: its middle's offset from the cell's turned.)
					val ca = fa - (SCALE - 1) / 2.0
					val cb = fb - (SCALE - 1) / 2.0
					val si = ((SCALE - 1) / 2.0 + ca * rx(turn, 1, 0) + cb * rx(turn, 0, 1)).roundToInt()
					val sj = ((SCALE - 1) / 2.0 + ca * ry(turn, 1, 0) + cb * ry(turn, 0, 1)).roundToInt()
					val k = (y * SCALE + sj) * outWidth + x * SCALE + si
					out[k] = mix(out[k], edge, cover)
				}
			}
		}
		return out
	}

	/**
	 * Whether an edge passes E's bottom right corner (0 no, 1 yes, 2 strongly), from E, F, H, I round it, G and C at
	 * the ends of its "/" through E, and the further texels beside the two diagonals (named by where they lie from E).
	 */
	private fun want(e: Int, f: Int, h: Int, i: Int, g: Int, c: Int, d: Int, b: Int, k: Int, o: Int, l: Int, n: Int): Byte {
		fun same(m: Int, p: Int) = distance(m, p) < SAME
		// (Two straight runs through the square, across or down: no edge at its corner.)
		if ((same(e, f) && same(h, i)) || (same(e, h) && same(f, i))) return 0
		val slash = CENTRE * distance(f, h) + distance(g, e) + distance(e, c) + distance(k, i) + distance(i, o)
		val back = CENTRE * distance(e, i) + distance(d, h) + distance(h, l) + distance(b, f) + distance(f, n)
		if (slash >= back || same(e, f) || same(e, h)) return 0
		return if (STRONG * slash < back) 2 else 1
	}

	/** How far apart two colours look: their difference in luma and chroma (BT.2020's weights), 0 to about 255. */
	private fun distance(a: Int, b: Int): Double {
		val r = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
		val g = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
		val bl = (a and 0xFF) - (b and 0xFF)
		val luma = 0.2627 * r + 0.6780 * g + 0.0593 * bl
		val blue = (bl - luma) / (2 * (1 - 0.0593))
		val red = (r - luma) / (2 * (1 - 0.2627))
		return sqrt(luma * luma + blue * blue + red * red)
	}

	/** [a] toward [b] by [t] (0xRRGGBB). */
	private fun mix(a: Int, b: Int, t: Double): Int {
		fun ch(shift: Int): Int {
			val x = (a shr shift) and 0xFF
			val y = (b shr shift) and 0xFF
			return ((x + (y - x) * t) + 0.5).toInt().coerceIn(0, 255) shl shift
		}
		return ch(16) or ch(8) or ch(0)
	}
}
