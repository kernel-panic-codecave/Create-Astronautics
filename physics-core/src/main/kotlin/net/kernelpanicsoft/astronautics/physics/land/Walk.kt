package net.kernelpanicsoft.astronautics.physics.land

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Ground to find a way over on foot (docs/space.md: Walking routes): [wide] by [high] cells of [cell] blocks, the first's corner at ([x0], [z0]), each its
 * height and what it is. A way's cost is the seconds it takes: longer uphill, much longer where it's too steep to walk, slower in water. Or, on [wheels],
 * a way fit to drive: round whatever's steep, out of the woods and the water.
 */
class Walk(val cell: Int, val x0: Double, val z0: Double, val wide: Int, val high: Int, private val wheels: Boolean = false) {
	val heights = ShortArray(wide * high)
	val kinds = ByteArray(wide * high)

	/** How much steeper what's in a cell is than from one to the next: ground's rougher the closer it's looked at. */
	private val rough = max(1.0, cell / FINE).pow(0.2)

	/** A way: places along it, the seconds from each to its end, how far that is, and what each is on ([kinds]). */
	class Way(val x: DoubleArray, val y: DoubleArray, val z: DoubleArray, val seconds: DoubleArray, val length: DoubleArray, val kinds: ByteArray) {
		val size get() = x.size
	}

	fun x(i: Int) = x0 + (i % wide + 0.5) * cell
	fun z(i: Int) = z0 + (i / wide + 0.5) * cell

	/** The cell ([x], [z]) is in, or the nearest to it. */
	fun at(x: Double, z: Double): Int = floor((z - z0) / cell).toInt().coerceIn(0, high - 1) * wide + floor((x - x0) / cell).toInt().coerceIn(0, wide - 1)

	/** Seconds over [along] blocks that rise [rise], on ground of [kind]. */
	private fun seconds(along: Double, rise: Double, kind: Byte): Double {
		val steep = abs(rise) / along * rough
		if (wheels) return along / PACE * (1.0 + 2.0 * steep + ROLLS * max(0.0, steep - GENTLE)) * when (kind) {
			UNSEEN -> 1.5
			WOODS -> 8.0
			WATER -> 60.0
			LAVA -> 400.0
			else -> 1.0
		}
		val slope = if (rise > 0.0) 1.0 + steep + CLIMB * max(0.0, steep - 1.0) else 1.0 + 0.2 * steep + DROP * max(0.0, steep - 1.0)
		return along / PACE * when (kind) {
			UNSEEN -> 1.4
			WOODS -> 1.15 * slope
			WATER -> 2.0 + slope - 1.0
			LAVA -> 200.0
			else -> slope
		}
	}

	private fun worse(a: Byte, b: Byte): Byte = if (weight(a) >= weight(b)) a else b
	private fun weight(kind: Byte) = when (kind) { LAVA -> 4; WATER -> 3; UNSEEN -> 2; WOODS -> 1; else -> 0 }
	private fun rise(a: Int, b: Int): Double = if (kinds[a] == UNSEEN || kinds[b] == UNSEEN) 0.0 else heights[b].toDouble() - heights[a]

	/** Seconds from cell [a] to [b], a step ([dx], [dz]) of [STEPS] on. */
	private fun step(a: Int, b: Int, dx: Int, dz: Int, along: Double): Double {
		if (abs(dx) + abs(dz) < 3) return seconds(along, rise(a, b), worse(kinds[a], kinds[b]))
		// (Two on and one aside: between the two it passes.)
		val p = a + dx / 2 + dz / 2 * wide; val q = b - dx / 2 - dz / 2 * wide
		val kind = worse(kinds[p], kinds[q])
		val mid = if (kinds[p] == UNSEEN || kinds[q] == UNSEEN || kinds[a] == UNSEEN || kinds[b] == UNSEEN) null else (heights[p] + heights[q]) / 2.0
		return seconds(along / 2, mid?.minus(heights[a]) ?: 0.0, worse(kinds[a], kind)) + seconds(along / 2, mid?.let { heights[b] - it } ?: 0.0, worse(kinds[b], kind))
	}

	/** Seconds straight from ([ax], [az]) to ([bx], [bz]). */
	fun straight(ax: Double, az: Double, bx: Double, bz: Double): Double {
		val far = hypot(bx - ax, bz - az)
		val n = max(1, ceil(far / cell).toInt())
		var all = 0.0
		var was = at(ax, az)
		for (k in 1..n) {
			val now = at(ax + (bx - ax) * k / n, az + (bz - az) * k / n)
			all += seconds(far / n, rise(was, now), worse(kinds[was], kinds[now]))
			was = now
		}
		return all
	}

	/** The quickest way from ([ax], [az]) to ([bx], [bz]), and [after] seconds and [beyond] blocks more at its end. */
	fun way(ax: Double, az: Double, bx: Double, bz: Double, after: Double = 0.0, beyond: Double = 0.0): Way {
		val from = at(ax, az); val to = at(bx, bz)
		val n = wide * high
		val best = FloatArray(n) { Float.POSITIVE_INFINITY }
		val came = IntArray(n) { -1 }
		val done = BooleanArray(n)
		val tx = to % wide; val tz = to / wide
		fun least(i: Int): Float = (hypot((i % wide - tx).toDouble(), (i / wide - tz).toDouble()) * cell / PACE).toFloat()
		val heap = Heap()
		best[from] = 0f
		heap.push(from, least(from))
		while (!heap.empty) {
			val i = heap.pop()
			if (done[i]) continue
			if (i == to) break
			done[i] = true
			val x = i % wide; val z = i / wide
			for (s in STEPS) {
				val nx = x + s.dx; val nz = z + s.dz
				if (nx !in 0 until wide || nz !in 0 until high) continue
				val j = nz * wide + nx
				if (done[j]) continue
				val c = best[i] + step(i, j, s.dx, s.dz, s.long * cell).toFloat()
				if (c < best[j]) { best[j] = c; came[j] = i; heap.push(j, c + least(j)) }
			}
		}
		val cells = ArrayList<Int>()
		var i = to
		while (i != -1) { cells += i; if (i == from) break; i = came[i] }
		cells.reverse()
		// (Its corners: the cells' steps go but sixteen ways, so where straight on is as quick, straight on.)
		val px = cells.mapTo(ArrayList(), ::x); val pz = cells.mapTo(ArrayList(), ::z)
		if (px.size == 1) { px += bx; pz += bz }
		px[0] = ax; pz[0] = az; px[px.size - 1] = bx; pz[pz.size - 1] = bz
		val corners = arrayListOf(0)
		pull(px, pz, cells, best, 0, px.size - 1, corners)
		return laid(corners.map { px[it] }, corners.map { pz[it] }, after, beyond)
	}

	private fun pull(px: List<Double>, pz: List<Double>, cells: List<Int>, best: FloatArray, a: Int, b: Int, out: MutableList<Int>) {
		if (b - a <= 1 || straight(px[a], pz[a], px[b], pz[b]) <= (best[cells[b]] - best[cells[a]]) * 1.01 + 0.1) { out += b; return }
		val mid = (a + b) / 2
		pull(px, pz, cells, best, a, mid, out)
		pull(px, pz, cells, best, mid, b, out)
	}

	/** The way by those corners, a place every cell or so. */
	private fun laid(cx: List<Double>, cz: List<Double>, after: Double, beyond: Double): Way {
		val xs = arrayListOf(cx[0]); val zs = arrayListOf(cz[0])
		for (k in 1 until cx.size) {
			val n = max(1, ceil(hypot(cx[k] - cx[k - 1], cz[k] - cz[k - 1]) / cell).toInt())
			for (m in 1..n) { xs += cx[k - 1] + (cx[k] - cx[k - 1]) * m / n; zs += cz[k - 1] + (cz[k] - cz[k - 1]) * m / n }
		}
		val size = xs.size
		val at = IntArray(size) { at(xs[it], zs[it]) }
		val seconds = DoubleArray(size); val length = DoubleArray(size)
		seconds[size - 1] = after; length[size - 1] = beyond
		for (k in size - 2 downTo 0) {
			val far = hypot(xs[k + 1] - xs[k], zs[k + 1] - zs[k])
			length[k] = length[k + 1] + far
			seconds[k] = seconds[k + 1] + if (far > 0.0) seconds(far, rise(at[k], at[k + 1]), worse(kinds[at[k]], kinds[at[k + 1]])) else 0.0
		}
		return Way(xs.toDoubleArray(), DoubleArray(size) { if (kinds[at[it]] == UNSEEN) Double.NaN else heights[at[it]].toDouble() }, zs.toDoubleArray(), seconds, length, ByteArray(size) { kinds[at[it]] })
	}

	/** Whether wheels can go all of [way] (but for what nobody's seen). */
	fun drivable(way: Way): Boolean = (0 until way.size).none { way.kinds[it] == WATER || way.kinds[it] == LAVA }

	/** Cells by how soon they might get there, the soonest first. */
	private class Heap {
		private var items = IntArray(1024)
		private var by = FloatArray(1024)
		private var size = 0
		val empty get() = size == 0

		fun push(item: Int, key: Float) {
			if (size == items.size) { items = items.copyOf(size * 2); by = by.copyOf(size * 2) }
			var k = size++
			while (k > 0) {
				val up = (k - 1) / 2
				if (by[up] <= key) break
				items[k] = items[up]; by[k] = by[up]
				k = up
			}
			items[k] = item; by[k] = key
		}

		fun pop(): Int {
			val top = items[0]
			val item = items[--size]; val key = by[size]
			var k = 0
			while (true) {
				var down = 2 * k + 1
				if (down >= size) break
				if (down + 1 < size && by[down + 1] < by[down]) down++
				if (by[down] >= key) break
				items[k] = items[down]; by[k] = by[down]
				k = down
			}
			items[k] = item; by[k] = key
			return top
		}
	}

	private class Step(val dx: Int, val dz: Int) { val long = sqrt((dx * dx + dz * dz).toDouble()) }

	companion object {
		const val UNSEEN: Byte = 0
		const val LAND: Byte = 1
		const val WOODS: Byte = 2
		const val WATER: Byte = 3
		const val LAVA: Byte = 4

		/** Blocks a second on the flat: the game's walk. */
		const val PACE = 4.317

		/** The finest cells there are: a step up a block each of them's no trouble. */
		const val FINE = 4.0

		/** How much slower what's steeper than a block a block is: blocks to be put or dug, going up; a drop to be let down. */
		private const val CLIMB = 8.0
		private const val DROP = 3.0

		/** On wheels: how steep is still gentle, and how much slower each that much steeper is. */
		private const val GENTLE = 0.3
		private const val ROLLS = 30.0

		private val STEPS: List<Step> = (-2..2).flatMap { dz -> (-2..2).map { dx -> Step(dx, dz) } }.filter { val a = abs(it.dx); val b = abs(it.dz); max(a, b) == 1 || a + b == 3 }
	}
}
