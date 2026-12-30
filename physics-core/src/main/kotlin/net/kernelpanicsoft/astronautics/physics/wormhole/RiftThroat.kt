package net.kernelpanicsoft.astronautics.physics.wormhole

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The jagged throat between a tear's two ends ([Rift]; A and B): what's inside its faces isn't there, but this. As a wormhole's throat is
 * a sphere at every place along it, this is a closed surface at every place [w][W] along it, 0 to [length]: [rift]'s own at A, and at B
 * the same turned through its middle, so what's square in at one side heads for the other, out of B still going the way it was; on the
 * way each is worn into the other, wider and narrower by turns and shoved aside, bent a little at each of its [Knot]s, and what's not
 * square in goes round it as it goes along, as round any throat: out where what's seen ahead of it is.
 *
 * It's a sheet in four dimensions: places (y, w), y by the rift's own axes (across, up, normal), where [slope]'s depth is nothing: at
 * w the places in either shape, each let in from its own end as deep as its knots say, whichever's wider there. (At B a place by
 * the rift there is −y.) Light and whatever falls go straight along it (geodesics): a step along the way they're going, back onto the sheet, and
 * their way tipped over with it ([carry]), exact however sharply it's bent. The shape's [soft] in it: a throat with every facet and twig of a rift
 * traps light and shows nothing.
 *
 * Straight in at A is on along w, at B back along it; whatever goes across there goes across still ([enter], [leave]).
 */
class RiftThroat(val rift: Rift, seed: Long) {
	/** From A to B (blocks). */
	val length = rift.reach

	/** At [w] along: how deep in A's shape and in B's the sheet runs ([a], [b]), narrower by [bulge] and moved [aside]. */
	class Knot(val w: Double, val a: Double, val b: Double, val bulge: Double, val aside: DoubleArray)

	val knots: List<Knot>

	init {
		val random = SeededRandom(Hash.of(seed, 0x7713L))
		val out = SIDEWAYS * rift.reach
		val thick = rift.pieces.maxOf { max(it.from, it.to) }
		fun some() = random.range(0.7, 1.3)
		fun deep(t: Double) = if (t < TURN) TRIM * out * t / TURN else TRIM * out + thick * (t - TURN) / (1.0 - TURN)
		knots = List(KNOTS) { i ->
			val end = i == 0 || i == KNOTS - 1
			val t = i / (KNOTS - 1.0) + if (end) 0.0 else random.range(-0.05, 0.05)
			val way = GOLDEN * i + random.nextDouble()
			val far = if (end) 0.0 else out * some()
			val uneven = if (end) 0.0 else 0.35
			// (At its other end each is deeper than the shape is anywhere: it says nothing there.)
			fun one(t: Double) = if (t == 1.0) thick + 2.0 * out else deep(t) * (1.0 + random.range(-uneven, uneven))
			Knot(t * length, one(t), one(1.0 - t),
				if (end) 0.0 else BULGE * out * (if (i % 2 == 1) -1.0 else 1.6) * some(),
				doubleArrayOf(far * cos(way), 0.5 * far * random.range(-1.0, 1.0), far * sin(way)))
		}
	}

	/** Its shape, blurred, and thickened till its faces are where they were, all in all (what's gone in is put on it, not far off): at each of [SIDE] places a side ([at]), across fastest, then up, then along the normal: how deep, and how fast it gets deeper each way. */
	val soft: FloatArray by lazy(::blurred)

	/** Where place [k] of [SIDE] is, along any of its axes. */
	private fun at(k: Int) = ((k + 0.5) / SIDE * 2.0 - 1.0) * MARGIN * rift.reach

	private fun blurred(): FloatArray {
		var from = DoubleArray(SIDE * SIDE * SIDE)
		val half = (BLOCK - 1) / 2.0
		val apart = 2.0 * MARGIN * rift.reach / SIDE
		IntStream.range(0, SIDE / BLOCK).parallel().forEach { bk ->
			val q = DoubleArray(3)
			fun middle(b: Int) = at(b * BLOCK) + half * apart
			for (bj in 0 until SIDE / BLOCK) for (bi in 0 until SIDE / BLOCK) {
				val near = rift.around(middle(bi), middle(bj), middle(bk), half * apart * sqrt(3.0))
				for (k in bk * BLOCK until (bk + 1) * BLOCK) for (j in bj * BLOCK until (bj + 1) * BLOCK) for (i in bi * BLOCK until (bi + 1) * BLOCK)
					from[(k * SIDE + j) * SIDE + i] = rift.clearance(at(i), at(j), at(k), near, q)
			}
		}
		val hard = from
		val wide = BLUR * rift.reach / apart
		val round = (3.0 * wide).toInt() + 1
		val part = DoubleArray(2 * round + 1) { exp(-0.5 * (it - round) * (it - round) / (wide * wide)) }.let { p -> p.sum().let { s -> DoubleArray(p.size) { p[it] / s } } }
		for (step in intArrayOf(1, SIDE, SIDE * SIDE)) {
			val was = from
			val to = DoubleArray(was.size)
			IntStream.range(0, SIDE).parallel().forEach { k ->
				for (n in k * SIDE * SIDE until (k + 1) * SIDE * SIDE) {
					val place = n / step % SIDE
					var sum = 0.0
					for (d in -round..round) sum += part[d + round] * was[n + ((place + d).coerceIn(0, SIDE - 1) - place) * step]
					to[n] = sum
				}
			}
			from = to
		}
		// (What's by its faces, by them still, half out and half in.)
		val by = hard.indices.filter { abs(hard[it]) < apart }
		val more = -by.sumOf { from[it] } / by.size
		for (n in from.indices) from[n] += more
		val out = FloatArray(4 * from.size)
		for (n in from.indices) {
			out[4 * n] = from[n].toFloat()
			for ((axis, step) in intArrayOf(1, SIDE, SIDE * SIDE).withIndex()) {
				val place = n / step % SIDE
				val less = if (place > 0) step else 0
				val more = if (place < SIDE - 1) step else 0
				out[4 * n + 1 + axis] = ((from[n + more] - from[n - less]) / (apart * (more + less) / step)).toFloat()
			}
		}
		return out
	}

	/** Into [out], [soft] between its places at [s] times ([x], [y], [z]). */
	private fun soft(x: Double, y: Double, z: Double, s: Double, out: DoubleArray) {
		fun place(v: Double) = ((s * v / (MARGIN * rift.reach) + 1.0) * 0.5 * SIDE - 0.5).coerceIn(0.0, SIDE - 1.001)
		val u = place(x)
		val v = place(y)
		val t = place(z)
		val i = u.toInt()
		val j = v.toInt()
		val k = t.toInt()
		out.fill(0.0)
		for (c in 0..7) {
			val di = c and 1
			val dj = c shr 1 and 1
			val dk = c shr 2
			val part = (if (di == 1) u - i else 1.0 - u + i) * (if (dj == 1) v - j else 1.0 - v + j) * (if (dk == 1) t - k else 1.0 - t + k)
			val n = 4 * (((k + dk) * SIDE + j + dj) * SIDE + i + di)
			for (m in 0..3) out[m] += part * soft[n + m]
		}
	}

	/** How far inside the sheet [x] (y, w) is (less than nothing: outside), and into [out] how fast that grows each way: square to the sheet. */
	fun slope(x: DoubleArray, out: DoubleArray): Double {
		val w = x[3].coerceIn(0.0, length)
		var i = 1
		while (i < knots.size - 1 && knots[i].w < w) i++
		val from = knots[i - 1]
		val to = knots[i]
		val long = to.w - from.w
		val s = (w - from.w) / long
		// (Past its ends it's as it is there.)
		val run = if (x[3] < 0.0 || x[3] > length) 0.0 else 1.0 / long
		val q = DoubleArray(3) { x[it] - from.aside[it] - s * (to.aside[it] - from.aside[it]) }
		val a = DoubleArray(4)
		val b = DoubleArray(4)
		soft(q[0], q[1], q[2], 1.0, a)
		soft(q[0], q[1], q[2], -1.0, b)
		val inA = a[0] - from.a - s * (to.a - from.a)
		val inB = b[0] - from.b - s * (to.b - from.b)
		val first = inA > inB
		out[3] = (to.bulge - from.bulge - if (first) to.a - from.a else to.b - from.b) * run
		for (k in 0..2) {
			out[k] = if (first) a[k + 1] else -b[k + 1]
			out[3] -= out[k] * (to.aside[k] - from.aside[k]) * run
		}
		return max(inA, inB) + from.bulge + s * (to.bulge - from.bulge)
	}

	/** Puts [x] on the sheet, by the nearest way (its w kept if [level]); which way's square to it there (unit), inward. */
	fun settle(x: DoubleArray, level: Boolean = false): DoubleArray {
		val n = DoubleArray(4)
		val most = 0.0125 * rift.reach
		for (k in 0 until if (level) 24 else 3) {
			val deep = slope(x, n)
			if (abs(deep) < 1e-6 * rift.reach) break
			val last = if (level) 2 else 3
			val by = (-deep / max((0..last).sumOf { n[it] * n[it] }, 0.05)).coerceIn(-most, most)
			for (i in 0..last) x[i] += n[i] * by
		}
		slope(x, n)
		return unit(n)
	}

	/** At [y] by the rift's axes, on or by one of its faces: straight into it (unit). */
	fun inward(y: DoubleArray): DoubleArray {
		val e = 0.004 * rift.reach
		val v = DoubleArray(3) { k ->
			fun off(by: Double) = rift.clearance(DoubleArray(3) { y[it] + if (it == k) by else 0.0 })
			off(e) - off(-e)
		}
		val l = sqrt(v.sumOf { it * it })
		return if (l < 1e-9) doubleArrayOf(0.0, 1.0, 0.0) else DoubleArray(3) { v[it] / l }
	}

	/** Somewhere on the sheet: [x] (y, w), square to it [n], and what's carried along with it, [ways], each along it: the way it's going first. */
	class Spot(val x: DoubleArray, var n: DoubleArray, val ways: Array<DoubleArray>) {
		fun copy() = Spot(x.copyOf(), n.copyOf(), Array(ways.size) { ways[it].copyOf() })
	}

	/** In by the face at [y] (by the rift's axes there) at A, or at B ([atB]), [ways] (by the same axes) with it. */
	fun enter(y: DoubleArray, atB: Boolean, ways: List<DoubleArray>): Spot {
		val m = inward(y)
		val s = if (atB) -1.0 else 1.0
		val spot = Spot(doubleArrayOf(s * y[0], s * y[1], s * y[2], if (atB) length else 0.0), doubleArrayOf(s * m[0], s * m[1], s * m[2], 0.0),
			Array(ways.size) { i ->
				val v = ways[i]
				val into = v[0] * m[0] + v[1] * m[1] + v[2] * m[2]
				doubleArrayOf(s * (v[0] - into * m[0]), s * (v[1] - into * m[1]), s * (v[2] - into * m[2]), s * into)
			})
		tip(spot, settle(spot.x, level = true))
		return spot
	}

	/** Out of a face: at B or A, where ([y], by the rift's axes there), and what's come with it ([ways], by them too). */
	class Out(val atB: Boolean, val y: DoubleArray, val ways: List<DoubleArray>)

	/** [spot], past one of its ends, out of the face there and as far off it as it's past. */
	fun leave(spot: Spot): Out {
		val atB = spot.x[3] > length / 2.0
		val s = if (atB) -1.0 else 1.0
		val y = DoubleArray(3) { s * spot.x[it] }
		// (From the soft shape's face to the rift's own, then off it.)
		var m = inward(y)
		repeat(60) {
			val deep = rift.clearance(y)
			if (abs(deep) < 1e-3) return@repeat
			m = inward(y)
			for (k in 0..2) y[k] -= (deep * 0.9).coerceIn(-2.0, 2.0) * m[k]
		}
		m = inward(y)
		val past = max(0.01, if (atB) spot.x[3] - length else -spot.x[3])
		val out = spot.copy()
		tip(out, doubleArrayOf(s * m[0], s * m[1], s * m[2], 0.0))
		for (k in 0..2) y[k] -= past * m[k]
		return Out(atB, y, out.ways.map { v -> DoubleArray(3) { s * v[it] + s * v[3] * m[it] } })
	}

	/** [spot] gone [far] (blocks) straight on, its first way (1 long). */
	fun go(spot: Spot, far: Double) {
		var left = far
		while (left > 0.0) {
			val step = minOf(left, STEP)
			for (k in 0..3) spot.x[k] += step * spot.ways[0][k]
			tip(spot, settle(spot.x))
			left -= step
		}
	}

	/** [spot]'s ways tipped over as the sheet is, from square to its n to square to [to]. */
	private fun tip(spot: Spot, to: DoubleArray) {
		for (v in spot.ways) carry(v, spot.n, to)
		spot.n = to
	}

	companion object {
		/** Places a side of [soft], how far it goes in its rift's reach, and how wide it's blurred. */
		const val SIDE = 64
		const val MARGIN = 1.35
		private const val BLUR = 0.103
		private const val BLOCK = 4

		const val KNOTS = 8

		/** How far aside the knots are, in its reach; by that, how deep its own shape's worn on the way, and how much it's wider or narrower. */
		private const val SIDEWAYS = 1.0 / 30.0
		private const val TRIM = 1.0
		private const val BULGE = 0.175

		/** How far along each shape's own lasts, before it goes in deep. */
		private const val TURN = 0.7

		/** How far a step along it is (blocks). */
		private const val STEP = 0.5

		private const val GOLDEN = 2.4

		/** [v], along a sheet square to [n], tipped over with it till it's square to [to]: turned in their plane, what's across that as it was. */
		fun carry(v: DoubleArray, n: DoubleArray, to: DoubleArray) {
			val c = 1.0 + (0..3).sumOf { n[it] * to[it] }
			val by = (0..3).sumOf { v[it] * to[it] }
			// (Folded right back: there's no telling which way over.)
			if (c < 1e-6) return
			for (k in 0..3) v[k] -= by / c * (n[k] + to[k])
		}

		private fun unit(v: DoubleArray): DoubleArray {
			val l = sqrt(v.sumOf { it * it })
			return if (l < 1e-9) doubleArrayOf(0.0, 0.0, 0.0, 1.0) else DoubleArray(v.size) { v[it] / l }
		}
	}
}
