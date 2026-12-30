package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A tear in space, by its seed: a solid shape, no throat to it, that's a way into another place with a tear like it. What goes in at
 * any of its faces is at the other at once, just where it was by it and moving as it was, so inside that one: ahead of it's
 * the other place, straight on, and behind it still the one it came from, where it's back again if it comes out that way: as a
 * wormhole's mouth is, with this shape for a sphere's. The other side's seen straight through its faces.
 *
 * It's a craggy ball, as wide one way as another (roughly: a big ship goes in from any side), lumps standing out of it all round, and
 * out of it every way as evenly the cracks: crooked branches that narrow to nothing, some with twigs of their own; all of it in flat facets as a
 * crystal is, and within [reach] of its middle. No two are alike: where its lumps are, how crooked it all is, how many its branches
 * are and how long, are its seed's, but it's never too narrow for a ship.
 */
class Rift(seed: Long, val reach: Double) {
	/** Its own axes: [up], leaning a little, and two square to that, [normal] level. */
	val normal: DoubleArray
	val up: DoubleArray
	val across: DoubleArray

	/** A length of it, by its axes (across, up, normal): from [a] to [b], how thick (its half) at each. */
	class Piece(val a: DoubleArray, val b: DoubleArray, val from: Double, val to: Double) {
		private val along = DoubleArray(3) { b[it] - a[it] }
		private val square = along.sumOf { it * it }

		/** Into [out], ([x], [y], [z]) from its middle line's nearest place; how thick it is there. */
		fun nearest(x: Double, y: Double, z: Double, out: DoubleArray): Double {
			val s = (((x - a[0]) * along[0] + (y - a[1]) * along[1] + (z - a[2]) * along[2]) / square).coerceIn(0.0, 1.0)
			out[0] = x - a[0] - s * along[0]
			out[1] = y - a[1] - s * along[1]
			out[2] = z - a[2] - s * along[2]
			return from + s * (to - from)
		}
	}

	val pieces: List<Piece>

	/** Which ways its facets face. */
	private val facets: Array<DoubleArray>

	init {
		val random = SeededRandom(Hash.of(seed, 0x7712L))
		val facing = random.range(0.0, 2.0 * PI)
		val lean = random.range(-LEAN, LEAN)
		normal = doubleArrayOf(cos(facing), 0.0, sin(facing))
		up = doubleArrayOf(-sin(facing) * sin(lean), cos(lean), cos(facing) * sin(lean))
		across = doubleArrayOf(-sin(facing) * cos(lean), -sin(lean), cos(facing) * cos(lean))
		// (Spread evenly over a sphere, then each put a little out.)
		val count = random.nextInt(MOST_FACETS - LEAST_FACETS + 1) + LEAST_FACETS
		facets = Array(count) { k ->
			val y = 1.0 - (2.0 * k + 1.0) / count
			val round = GOLDEN * k
			val r = sqrt(1.0 - y * y)
			unit(DoubleArray(3) { doubleArrayOf(r * cos(round), y, r * sin(round))[it] + random.range(-0.15, 0.15) })
		}
		val made = draw(random)
		val scale = reach / made.maxOf { maxOf(length(it.a), length(it.b)) }
		fun scaled(v: DoubleArray) = DoubleArray(3) { v[it] * scale }
		fun sized(thicker: Double) = made.map { Piece(scaled(it.a), scaled(it.b), it.from * scale * thicker, it.to * scale * thicker) }
		// (Long branches leave the ball small for its reach: all of it's thicker then, till a ship fits.)
		val first = sized(1.0)
		val q = DoubleArray(3)
		val thicker = first.minOf { piece ->
			val thick = piece.nearest(0.0, 0.0, 0.0, q)
			if (thick > 0.0) (MIDDLE * reach + facets.maxOf { n -> maxOf(0.0, q[0] * n[0] + q[1] * n[1] + q[2] * n[2]) }) / thick else Double.MAX_VALUE
		}
		pieces = if (thicker > 1.0) sized(thicker) else first
	}

	/** ([x], [y], [z]) from its middle, by its axes (across, up, normal). */
	fun place(x: Double, y: Double, z: Double): DoubleArray {
		fun along(v: DoubleArray) = x * v[0] + y * v[1] + z * v[2]
		return doubleArrayOf(along(across), along(up), along(normal))
	}

	/** How far inside it ([x], [y], [z]) by its axes is (blocks); less than nothing outside it, and then never farther than it is. */
	fun clearance(x: Double, y: Double, z: Double): Double = clearance(x, y, z, pieces, DoubleArray(3))

	/** The same, of only [among] its pieces ([around]'s, say); [q]: room to work in. */
	fun clearance(x: Double, y: Double, z: Double, among: List<Piece>, q: DoubleArray): Double {
		var best = -Double.MAX_VALUE
		for (i in among.indices) {
			val piece = among[i]
			val thick = piece.nearest(x, y, z, q)
			// (No facet has less than this of it: most pieces are too far off to matter.)
			if (thick - LEAST * length(q) <= best) continue
			var most = 0.0
			for (n in facets) most = maxOf(most, q[0] * n[0] + q[1] * n[1] + q[2] * n[2])
			best = maxOf(best, thick - most)
		}
		return best
	}

	fun clearance(p: DoubleArray) = clearance(p[0], p[1], p[2])

	/** The pieces that say how far inside it anywhere within [round] of ([x], [y], [z]) is: the rest are all farther there. */
	fun around(x: Double, y: Double, z: Double, round: Double): List<Piece> {
		val q = DoubleArray(3)
		val each = pieces.map { clearance(x, y, z, listOf(it), q) }
		// (Each changes by no more than this over that far: a block a block, and what it narrows by.)
		val least = each.max() - 2.0 * STEEPEST * round
		return pieces.filterIndexed { i, _ -> each[i] >= least }
	}

	/** Where something going straight from [a] to [b] (each a [place]) goes into it; null if it doesn't, or starts inside. */
	fun entered(a: DoubleArray, b: DoubleArray): DoubleArray? {
		val along = DoubleArray(3) { b[it] - a[it] }
		val length = length(along)
		fun at(t: Double) = DoubleArray(3) { a[it] + along[it] * t }
		var out = clearance(a)
		if (out >= 0.0 || length == 0.0) return null
		var before = 0.0
		var t = 0.0
		while (t < 1.0) {
			t = minOf(1.0, t + maxOf(-0.6 * out, 0.05) / length)
			out = clearance(at(t))
			if (out >= 0.0) {
				var past = t
				repeat(12) { ((before + past) / 2.0).let { if (clearance(at(it)) >= 0.0) past = it else before = it } }
				return at(past)
			}
			before = t
		}
		return null
	}

	/** Its thickest place on the way straight in at [at] going [way] (of length 1), before it's out again. */
	fun deepest(at: DoubleArray, way: DoubleArray): DoubleArray {
		var best = at
		var most = clearance(at)
		var t = 0.5
		while (t < 2.0 * reach) {
			val p = DoubleArray(3) { at[it] + way[it] * t }
			val here = clearance(p)
			if (here < 0.0) break
			if (here > most) { most = here; best = p }
			t += 0.5
		}
		return best
	}

	/** A shape, its ball some 1 round. */
	private fun draw(random: SeededRandom): List<Piece> {
		val crooked = random.range(0.6, 1.7)
		val long = random.range(1.0, 1.6)
		val twigs = random.range(0.3, 0.8)
		val out = ArrayList<Piece>()
		// (Spread evenly round, from anywhere, each put a little out.)
		val pole = unit(DoubleArray(3) { random.range(-1.0, 1.0) })
		val side = unit(cross(pole, if (abs(pole[1]) < 0.9) doubleArrayOf(0.0, 1.0, 0.0) else doubleArrayOf(1.0, 0.0, 0.0)))
		val other = cross(pole, side)
		fun ways(count: Int, uneven: Double) = List(count) { k ->
			val y = 1.0 - (2.0 * k + 1.0) / count
			val r = sqrt(1.0 - y * y)
			unit(DoubleArray(3) { r * cos(GOLDEN * k) * side[it] + y * pole[it] + r * sin(GOLDEN * k) * other[it] + random.range(-uneven, uneven) })
		}
		val core = random.range(0.72, 0.82)
		for (way in ways(random.nextInt(6) + 9, 0.2)) {
			val thick = random.range(0.28, 0.45)
			val far = random.range(0.9, 1.2) - thick
			out += Piece(DoubleArray(3), DoubleArray(3) { way[it] * far }, core, maxOf(thick, core - 0.6 * far))
		}
		for (way in ways(random.nextInt(11) + 14, 0.25)) {
			val root = random.range(0.55, 0.75)
			branch(out, DoubleArray(3) { way[it] * root }, way, random.range(0.75, 1.0) * long, random.range(0.2, 0.3), crooked, twigs, random)
		}
		return out
	}

	/** Into [out], a branch from [root] going [way], [length] long, [thick] (its half) there, to a point, as [crooked] as the rest; [twigs]: how likely one is at each of its places. */
	private fun branch(out: MutableList<Piece>, root: DoubleArray, way: DoubleArray, length: Double, thick: Double, crooked: Double, twigs: Double, random: SeededRandom) {
		val side = unit(cross(way, if (abs(way[1]) < 0.9) doubleArrayOf(0.0, 1.0, 0.0) else doubleArrayOf(1.0, 0.0, 0.0)))
		val other = cross(way, side)
		var round = random.range(0.0, 2.0 * PI)
		var from = root
		var was = thick
		for (k in 1..BRANCH) {
			val s = k.toDouble() / BRANCH
			round += GOLDEN + random.range(-0.5, 0.5)
			val off = if (k == BRANCH) 0.0 else random.range(0.05, 0.11) * length * crooked
			val to = DoubleArray(3) { root[it] + way[it] * s * length + (side[it] * cos(round) + other[it] * sin(round)) * off }
			val now = if (k == BRANCH) 0.0 else thick * (1.0 - s) * random.range(0.8, 1.1)
			out += Piece(from, to, was, now)
			if (k in 2 until BRANCH && random.chance(twigs)) {
				val turn = random.range(0.6, 1.0)
				val off2 = random.range(0.0, 2.0 * PI)
				val going = DoubleArray(3) { way[it] * cos(turn) + (side[it] * cos(off2) + other[it] * sin(off2)) * sin(turn) }
				branch(out, to, going, random.range(0.3, 0.5) * length, 0.75 * now, crooked, 0.0, random)
			}
			from = to
			was = now
		}
	}

	private companion object {
		/** Lengths of a branch. */
		const val BRANCH = 5

		/** How deep its middle is at least, of its reach. */
		const val MIDDLE = 0.3

		/** How far it leans at most (radians). */
		const val LEAN = 0.3

		const val LEAST_FACETS = 14
		const val MOST_FACETS = 24

		/** The least part of a way out that's along some facet's. */
		const val LEAST = 0.6

		/** The most any piece's depth changes a block. */
		const val STEEPEST = 1.7

		/** What spreads things evenly round (radians). */
		const val GOLDEN = 2.399963

		fun length(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
		fun unit(v: DoubleArray) = length(v).let { l -> DoubleArray(3) { v[it] / l } }
		fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
	}
}
