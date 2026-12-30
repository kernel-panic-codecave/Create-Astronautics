package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicReferenceArray
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Where [land]'s water runs: channels in five sizes. Each size is a lattice over the ground, a spring somewhere in each of
 * its cells, each joined to whichever by it is nearer (as water goes) a channel of the sizes over it, till one's near enough to
 * run into (TerraForged's rivers are joined so, cell to lowest cell: MIT). The widest, the great rivers', are worked out over the whole planet at once,
 * out from its seas, so all of them reach one; the rest where they're asked for.
 *
 * A channel never rises on its way down: its spring's as high as the ground the wider channels leave there, or as the next
 * down it, whichever's higher.
 *
 * A lake is a reach of one, above where it runs into the next: level there, and swollen ([Lake]). A few of the great rivers,
 * where it's dry, end in one that has no way out ([Great.sink]).
 *
 * A few of the least rivers go under the ground a way ([Under]): into a cave where their valley's filled across, and out of one at the lower end.
 *
 * The lattices fold with the ground (GuyouMap): each cell and the one it's turned onto are one, worked out once.
 */
internal class Drainage(private val land: Land) {
	/** What's at a place: how high its ground is ([floor]); how much of what's left to its summit the finer valleys left out come to ([evened]);
	 * its river's top, if it's in one ([wet]), and bed, or the least its ground is as one's bank (0: it isn't); how far it is from any channel ([apart]), and from one with a river in it ([shore]); its valley's floor; the highest its rock would stand there ([held]). */
	class Query {
		/** How high the plateau is a canyon's cut in there (0: none is), how far its edge is jagged (blocks) and where its ledges are; and, so asked, how high the ground is in it. */
		var plateau = 0.0
		var jag = 0.0
		var ledges = 0.0
		var canyon = Double.MAX_VALUE

		var floor = 0.0
		var evened = 0.0
		var wet = Double.MAX_VALUE
		var bed = 0.0
		var bank = 0.0
		var apart = 0.0
		var shore = 0.0
		/** The lowest a glacier comes to there (as asked; [Double.MAX_VALUE]: none does), and how many there are, how high each stands, and the river it's in place of ([rivers]). */
		var lowest = Double.MAX_VALUE
		var glaciers = 0
		val ices = DoubleArray(12)
		val rivers = DoubleArray(12)
		var valley = 0.0
		var held = 0.0
		/** Whether that river's a lake there. */
		var lake = false

		/** Whether it's told of streams under the ground ([Under]; else they're rivers like any other); and the nearest it's by, if there is: how far off its middle is, its water's top, half its width, and how far (blocks) from where it goes in or comes out. */
		var unders = false
		var under = Double.MAX_VALUE
		var underLevel = 0.0
		var underWide = 0.0
		var underEnd = 0.0

		/** The channel its water runs to (that it climbs from): how far it is to the sea so; how far to it, where, how high it is there and how far down to the sea from there. */
		var way = 0.0
		var off = 0.0
		var x = 0.0
		var z = 0.0
		var level = 0.0
		var down = 0.0

		/** Which way that channel runs there. */
		var runX = 0.0
		var runZ = 0.0
		internal var count = 0
		internal val offs = DoubleArray(MOST)
		internal val tops = DoubleArray(MOST)
		internal val runs = Array(6) { DoubleArray(MOST) }
		internal val rounds = arrayOfNulls<Round>(SIZES)
	}

	/** A cell's spring: where in the cell it is, what country, how far from the sea as water goes, how high the ground the wider channels leave is there, and the nearest of those. */
	private class Spring(val x: Double, val z: Double, val sea: Boolean, val way: Double, val floor: Double,
		val off: Double, val toX: Double, val toZ: Double, val toLevel: Double, val toDown: Double, val runX: Double, val runZ: Double, val left: Double) {
		/** The lower, and the nearer the sea, the less: water runs from the greater to the less. */
		val key = if (sea) -1.0 else floor + DOWN * way
	}

	/** A channel from its spring down, its bends ([xs], [zs]: points [apart] at most) from there; how high it is at either end, how far from the sea as water goes, and how wide; and how much further up the hill its valley's head comes ([head]: what nothing runs into, only). */
	private class Channel(val xs: DoubleArray, val zs: DoubleArray, val top: Double, val end: Double, val down: Double, val endDown: Double, val wide: Double, val endWide: Double, val head: Double, val lake: Lake?) {
		var x0 = 0.0; var x1 = 0.0; var z0 = 0.0; var z1 = 0.0
		var apart = 1e-6

		/** Where it's under the ground, once that's been asked ([under]; [OPEN]: nowhere). */
		@Volatile var under: Under? = null
		init {
			for (k in 1 until xs.size) apart = max(apart, sqrt((xs[k] - xs[k - 1]) * (xs[k] - xs[k - 1]) + (zs[k] - zs[k - 1]) * (zs[k] - zs[k - 1])))
			for (x in xs) { x0 = min(x0, x); x1 = max(x1, x) }
			for (z in zs) { z0 = min(z0, z); z1 = max(z1, z) }
		}

		/** How high it is [at] of the way down: steeper the higher up it; level where it's a lake. */
		fun level(way: Double): Double {
			val at = if (lake == null) way else min(way / lake.from, 1.0)
			val up = max(1.0 - at / HEAD_LONG, 0.0)
			return end + (top - end) * (1.0 - at) * (1.0 - 0.6 * at) + head * up * up
		}
	}

	/** The reach of a channel that's under the ground: [from] so much of the way down it [to] so much, [long] the whole of it (blocks). */
	private class Under(val from: Double, val to: Double, val long: Double)

	/** A channel's lake: [from] so much of the way down it to its end, [half] as wide as it is at its widest (blocks); [last]: it has no way out, and is widest at its end. */
	private class Lake(val from: Double, val half: Double, val last: Boolean, val seed: Long) {
		private val turns = DoubleArray(6) { (Hash.mix(seed + 31L * it) ushr 11) * (2.0 * PI / (1L shl 53)) }

		/** How far out from its middle its shore is, [at] of the way down the channel, but for its bays. */
		fun half(at: Double): Double {
			val t = ((at - from) / (1.0 - from)).coerceIn(0.0, 1.0)
			return half * if (last) sqrt(t * (2.0 - t)) else sqrt(4.0 * t * (1.0 - t))
		}

		/** How much further out it is, or less, at ([x], [z]) from the channel's spring: in bays and points. */
		fun bays(x: Double, z: Double): Double {
			var sum = 0.0
			var by = 0.3; var fine = 2.2 / half
			for (n in 0 until 3) {
				sum += by * sin(fine * (x * 0.8 + z * 0.6) + turns[2 * n]) * sin(fine * (z * 0.8 - x * 0.6) + turns[2 * n + 1])
				by *= 0.6; fine *= 2.3
			}
			return 1.0 + sum
		}
	}

	/** The channels that come by a cell ([i], [j]) of one size: which, where from, and which way round (1, or −1 turned): [count] of them. */
	internal class Round {
		var i = Int.MIN_VALUE
		var j = 0
		var count = 0
		internal val channels = arrayOfNulls<Any>(ROUND)
		val x = DoubleArray(ROUND)
		val z = DoubleArray(ROUND)
		val sign = DoubleArray(ROUND)
		val cells = LongArray(ROUND)
	}

	private fun round(size: Size, i: Int, j: Int, q: Query): Round {
		val round = q.rounds[size.level] ?: Round().also { q.rounds[size.level] = it }
		if (round.i == i && round.j == j) return round
		round.i = Int.MIN_VALUE
		var n = 0
		fun add(ci: Int, cj: Int) {
			val own = size.own(ci, cj)
			val key = own and 1L.inv()
			val channel = channel(size, key) ?: return
			val spring = spring(size, key)
			round.channels[n] = channel
			round.x[n] = there(size, ci, cj, spring.x, own, true)
			round.z[n] = there(size, ci, cj, spring.z, own, false)
			round.sign[n] = if (own and 1L != 0L) -1.0 else 1.0
			round.cells[n] = key
			n++
		}
		for (cj in j - 2..j + 2) for (ci in i - 2..i + 2) add(ci, cj)
		// (And any from farther that comes within reach of this: one with nowhere lower beside it runs to a wider one, however far.)
		if (size.level == 1 || size.level == 2) for (bj in (j - AFAR shr BLOCK)..(j + AFAR shr BLOCK)) for (bi in (i - AFAR shr BLOCK)..(i + AFAR shr BLOCK)) for (far in longs(size, bi, bj)) {
			if (n == ROUND || max(abs(far.i - i), abs(far.j - j)) <= 2) continue
			if (far.x1 < i - REACH || far.x0 > i + 1 + REACH || far.z1 < j - REACH || far.z0 > j + 1 + REACH) continue
			add(far.i, far.j)
		}
		round.count = n; round.i = i; round.j = j
		return round
	}

	/** The cell a channel comes from that runs farther than those round it look; and what it's within, in cells. */
	private class Afar(val i: Int, val j: Int, val x0: Double, val z0: Double, val x1: Double, val z1: Double)

	/** Those of a block ([bi], [bj]) of cells. */
	private fun longs(size: Size, bi: Int, bj: Int): Array<Afar> = kept(size.longs, (bi.toLong() shl 32) or (bj.toLong() and 0xffffffffL)) {
		// (Shorter, and it's hardly out of the cells by its own.)
		val found = ArrayList<Afar>(0)
		for (cj in (bj shl BLOCK) until (bj + 1 shl BLOCK)) for (ci in (bi shl BLOCK) until (bi + 1 shl BLOCK)) {
			val own = size.own(ci, cj)
			val spring = spring(size, own and 1L.inv())
			if (spring.sea || spring.off == Double.MAX_VALUE || spring.off < 1.4 * size.cell || join(size, own and 1L.inv()) !== STAY) continue
			// (Straight there, but for its windings.)
			val sign = if (own and 1L != 0L) -1.0 else 1.0
			val x = there(size, ci, cj, spring.x, own, true) / size.cell; val z = there(size, ci, cj, spring.z, own, false) / size.cell
			val tx = x + sign * (spring.toX - spring.x) / size.cell; val tz = z + sign * (spring.toZ - spring.z) / size.cell
			val wind = 0.4 * spring.off / size.cell
			found += Afar(ci, cj, min(x, tx) - wind, min(z, tz) - wind, max(x, tx) + wind, max(z, tz) + wind)
		}
		found.toTypedArray()
	}

	private inner class Size(val level: Int, cells: Int) : Lattice(land.side.toDouble(), cells) {
		val springs = AtomicReferenceArray<Kept<Spring>>(KEPT)
		val channels = AtomicReferenceArray<Kept<Channel?>>(KEPT)
		val courses = AtomicReferenceArray<Kept<Channel?>>(KEPT)
		val joins = AtomicReferenceArray<Kept<IntArray>>(KEPT)
		val flows = AtomicReferenceArray<Kept<Int>>(KEPT)
		val longs = AtomicReferenceArray<Kept<Array<Afar>>>(KEPT)
	}

	private class Kept<T>(val key: Long, val value: T)

	private inline fun <T> kept(all: AtomicReferenceArray<Kept<T>>, key: Long, make: () -> T): T {
		val slot = ((key * -0x61c8864680b583ebL) ushr (64 - KEPT_BITS)).toInt()
		all.get(slot)?.let { if (it.key == key) return it.value }
		return make().also { all.set(slot, Kept(key, it)) }
	}

	private val sizes: List<Size> = run {
		var cells = 2 * max(4, (land.side / 2.0 / WIDEST).roundToInt())
		List(SIZES) { n -> Size(n, cells).also { cells *= 4 } }
	}

	/** How many sizes there are to be seen in ground looked at every [cell] blocks. */
	fun levels(cell: Double): Int = sizes.count { it.level == 0 || it.cell >= 3.0 * cell }

	// The great rivers: over the whole planet, each cell's next one down, how high, how far, how much runs in it.

	private inner class Great {
		val size = sizes[0]
		val n = size.cells
		val x = DoubleArray(n * n)
		val z = DoubleArray(n * n)
		val sea = BooleanArray(n * n)
		val next = IntArray(n * n) { -1 }
		val down = DoubleArray(n * n)
		val top = DoubleArray(n * n) { land.settings.sea }
		val flow = IntArray(n * n) { 1 }
		/** Where a river ends in a lake with no way out. */
		val sink = BooleanArray(n * n)

		init {
			val low = DoubleArray(n * n)
			val hard = DoubleArray(n * n)
			IntStream.range(0, n).parallel().forEach { j ->
				val country = Land.Country()
				for (i in 0 until n) {
					val k = j * n + i
					val own = size.own(i, j)
					if (own and 1L != 0L) continue
					place(size, i, j) { px, pz -> x[k] = px; z[k] = pz }
					land.country(x[k], z[k], country)
					sea[k] = country.inland < Land.COAST
					low[k] = country.low
					sink[k] = country.inland > SINK_INLAND && land.dry(x[k], z[k]) && unit(hash(0, i, j), 9) < SINKS
					hard[k] = 1.0 + 3.0 * country.range + 0.8 * country.table + 0.7 * unit(hash(0, i, j), 5)
				}
			}
			// (Out from the seas, the nearest first.)
			val open = PriorityQueue<Pair<Double, Int>>(compareBy({ it.first }, { it.second }))
			val far = DoubleArray(n * n) { Double.MAX_VALUE }
			val done = BooleanArray(n * n)
			val order = ArrayList<Int>()
			for (k in 0 until n * n) if (sea[k] || sink[k]) { far[k] = 0.0; open += 0.0 to k; if (sink[k]) top[k] = low[k] }
			while (true) {
				val (at, k) = open.poll() ?: break
				if (done[k]) continue
				done[k] = true
				order += k
				val i = k % n; val j = k / n
				for (dj in -1..1) for (di in -1..1) {
					if (di == 0 && dj == 0) continue
					val own = size.own(i + di, j + dj)
					val o = index(own)
					if (o == k || sea[o] || sink[o]) continue
					val px = there(size, i + di, j + dj, x[o], own, true); val pz = there(size, i + di, j + dj, z[o], own, false)
					val long = sqrt((px - x[k]) * (px - x[k]) + (pz - z[k]) * (pz - z[k]))
					val to = at + long * 0.5 * (hard[k] + hard[o])
					if (to >= far[o]) continue
					far[o] = to; next[o] = k
					down[o] = down[k] + ALONG * long
					top[o] = min(max(top[k] + 0.2, low[o]), top[k] + STEEPEST * long)
					open += to to o
				}
			}
			for (k in order.asReversed()) if (next[k] >= 0) flow[next[k]] += flow[k]
		}

		fun index(own: Long) = ((own and 0xffffffffL) shr 1).toInt() * n + (own shr 32).toInt()
	}

	/** Coordinate of own cell's place [at], as it is in cell ([i], [j]) (its x, or its z): turned half round, if that is. */
	private fun there(size: Size, i: Int, j: Int, at: Double, own: Long, x: Boolean): Double {
		val cell = if (x) i else j
		val home = if (x) (own shr 32).toInt() else ((own and 0xffffffffL) shr 1).toInt()
		val inside = at - home * size.cell
		return cell * size.cell + if (own and 1L != 0L) size.cell - inside else inside
	}

	/** One for each size's springs: to work out one's, only wider ones' are asked for. */
	private val queries = ThreadLocal.withInitial { Array(SIZES) { Query() } }

	private val great by lazy { Great() }

	private fun hash(level: Int, i: Int, j: Int): Long = Hash.mix(Hash.mix(land.seed + level * 7919L) xor (i.toLong() shl 32) xor j.toLong())
	private fun unit(hash: Long, n: Int): Double = (Hash.mix(hash + n) ushr 11) * (1.0 / (1L shl 53))

	/** Where in own cell ([i], [j]) its spring is. */
	private inline fun place(size: Size, i: Int, j: Int, to: (Double, Double) -> Unit) {
		val h = hash(size.level, i, j)
		// (One the ground turns about: in its middle, so it's on itself.)
		val still = (size.cells / 2 - 1 - i).mod(size.cells) == i && (size.cells / 2 - 1 - j).mod(size.cells) == j
		to((i + if (still) 0.5 else 0.12 + 0.76 * unit(h, 1)) * size.cell, (j + if (still) 0.5 else 0.12 + 0.76 * unit(h, 2)) * size.cell)
	}

	private fun spring(size: Size, own: Long): Spring = kept(size.springs, own) {
		val i = (own shr 32).toInt(); val j = ((own and 0xffffffffL) shr 1).toInt()
		if (size.level == 0) {
			val k = great.index(own)
			return@kept Spring(great.x[k], great.z[k], great.sea[k], great.down[k], great.top[k], 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
		}
		var x = 0.0; var z = 0.0
		place(size, i, j) { px, pz -> x = px; z = pz }
		val country = Land.Country()
		land.country(x, z, country)
		if (country.inland < Land.COAST) return@kept Spring(x, z, true, -1.0, land.settings.sea, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
		val q = queries.get()[size.level]
		ask(x, z, country, size.level, q)
		Spring(x, z, false, q.way, q.floor, q.off, q.x, q.z, q.level, q.down, q.runX, q.runZ, max(country.summit - q.floor, 0.0))
	}

	/** Which cell by own cell [own] its spring runs to (−1 to 1 each way); 0, 0 if to a wider channel, or nowhere. */
	private fun join(size: Size, own: Long): IntArray = kept(size.joins, own) {
		val here = spring(size, own)
		if (here.sea || here.off < NEAR * size.cell) return@kept STAY
		// (To the lowest by it, but none much higher, nor over a wider channel: then to that, however far.)
		val found = here.off < Double.MAX_VALUE
		val side = here.runX * (here.z - here.toZ) - here.runZ * (here.x - here.toX)
		val i = (own shr 32).toInt(); val j = ((own and 0xffffffffL) shr 1).toInt()
		var best = here.key
		var to = STAY
		for (dj in -1..1) for (di in -1..1) {
			if (di == 0 && dj == 0) continue
			val by = spring(size, size.own(i + di, j + dj) and 1L.inv())
			if (by.key >= best) continue
			if (found && !by.sea) {
				if (by.floor > here.floor + 1.0) continue
				if (by.off < 2.0 * size.cell && here.off < 2.0 * size.cell && (by.runX * (by.z - by.toZ) - by.runZ * (by.x - by.toX)) * side < 0.0) continue
			}
			best = by.key
			to = intArrayOf(di, dj)
		}
		to
	}

	/** How many springs' water own cell [own]'s has in it, its own too. */
	private fun flow(size: Size, own: Long, deep: Int = 0): Int = kept(size.flows, own) {
		val i = (own shr 32).toInt(); val j = ((own and 0xffffffffL) shr 1).toInt()
		var sum = 1
		if (deep < 12) for (dj in -1..1) for (di in -1..1) {
			if (di == 0 && dj == 0) continue
			val by = size.own(i + di, j + dj)
			val to = join(size, by and 1L.inv())
			val sign = if (by and 1L != 0L) -1 else 1
			if ((to[0] != 0 || to[1] != 0) && to[0] * sign == -di && to[1] * sign == -dj) sum += flow(size, by and 1L.inv(), deep + 1)
		}
		sum
	}

	private fun wide(level: Int, flow: Int): Double = when (level) {
		0 -> min(16.0 + 7.0 * ln(flow.toDouble()), 64.0)
		1 -> min(5.0 + 3.6 * sqrt(flow.toDouble()), 18.0)
		2 -> if (flow >= 3) min(2.6 + 0.6 * sqrt(flow.toDouble()), 5.0) else 0.0
		else -> 0.0
	}

	/** Which way great river cell [k]'s runs, or 0, 0. */
	private fun toNext(k: Int): DoubleArray {
		val g = great
		val size = g.size
		val i = k % g.n; val j = k / g.n
		if (g.next[k] >= 0) for (dj in -1..1) for (di in -1..1) {
			val by = size.own(i + di, j + dj)
			if (di == 0 && dj == 0 || g.index(by) != g.next[k]) continue
			return doubleArrayOf(there(size, i + di, j + dj, g.x[g.next[k]], by, true) - g.x[k], there(size, i + di, j + dj, g.z[g.next[k]], by, false) - g.z[k])
		}
		return doubleArrayOf(0.0, 0.0)
	}

	/** Own cell [own]'s channel, as it runs: to the first other of its size it'd cross that starts lower, and into that there. */
	private fun channel(size: Size, own: Long): Channel? = if (size.level > 2 || !CUTS) course(size, own) else kept(size.channels, own) { course(size, own)?.let { met(size, own, it, true) } }

	/** Own cell [own]'s channel [it], but ending where it first crosses another: of its size, that starts lower ([same]); or a wider one, however high (it's raised to that, if it must be). */
	private fun met(size: Size, own: Long, it: Channel, same: Boolean): Channel {
		val pieces = it.xs.size - 1
		var at = 1.0 - ENDS / max(pieces.toDouble(), ENDS + 1.0)
		if (it.lake != null) at = min(at, it.lake.from)
		var into: Channel? = null; var on = 0.0
		crossed(size, own, it, if (same) size.level..size.level else 0 until size.level) { by, x, z, sign, cell ->
			if (same && !(by.top < it.top || by.top == it.top && by.down < it.down)) return@crossed
			val first = crossing(it, by, x, z, sign, at) ?: return@crossed
			// (If that itself runs so far, and not into another before.)
			val whole = if (same) channel(size, cell) ?: return@crossed else by
			val there = if (whole === by) first else crossing(it, whole, x, z, sign, at) ?: return@crossed
			at = there[0]; on = there[1]; into = whole
		}
		val to = into ?: return it
		val k = min((at * pieces).toInt(), pieces - 1); val f = at * pieces - k
		val xs = it.xs.copyOf(k + 2); val zs = it.zs.copyOf(k + 2)
		xs[k + 1] = it.xs[k] + (it.xs[k + 1] - it.xs[k]) * f; zs[k + 1] = it.zs[k] + (it.zs[k + 1] - it.zs[k]) * f
		val end = to.level(on); val endDown = to.down + (to.endDown - to.down) * on
		var long = 0.0
		for (n in 0..k) long += sqrt((xs[n + 1] - xs[n]) * (xs[n + 1] - xs[n]) + (zs[n + 1] - zs[n]) * (zs[n + 1] - zs[n]))
		return Channel(xs, zs, max(it.top, end), end, max(it.down, endDown + ALONG * long), endDown, it.wide, it.wide + (it.endWide - it.wide) * at, it.head, null)
	}

	/** The channels (as they'd run but for those they cross) that may come across [it], own cell [own]'s, of [levels] (its own, or wider): where each's spring is from its own, and which way round. */
	private fun crossed(size: Size, own: Long, it: Channel, levels: IntRange, each: (by: Channel, x: Double, z: Double, sign: Double, cell: Long) -> Unit) {
		val here = spring(size, own)
		for (n in levels) {
			val by = sizes[n]; val same = n == size.level
			val i0 = floor((here.x + it.x0) / by.cell).toInt(); val i1 = floor((here.x + it.x1) / by.cell).toInt()
			val j0 = floor((here.z + it.z0) / by.cell).toInt(); val j1 = floor((here.z + it.z1) / by.cell).toInt()
			fun near(ci: Int, cj: Int) {
				val o = by.own(ci, cj); val cell = o and 1L.inv()
				if (same && cell == own) return
				val other = (if (same) course(by, cell) else channel(by, cell)) ?: return
				val from = spring(by, cell)
				val sign = if (o and 1L != 0L) -1.0 else 1.0
				val x = there(by, ci, cj, from.x, o, true) - here.x; val z = there(by, ci, cj, from.z, o, false) - here.z
				val ax = x + sign * other.x0; val bx = x + sign * other.x1; val az = z + sign * other.z0; val bz = z + sign * other.z1
				if (max(ax, bx) < it.x0 || min(ax, bx) > it.x1 || max(az, bz) < it.z0 || min(az, bz) > it.z1) return
				each(other, x, z, sign, cell)
			}
			for (cj in j0 - 1..j1 + 1) for (ci in i0 - 1..i1 + 1) near(ci, cj)
			if (n > 0) for (bj in (j0 - AFAR shr BLOCK)..(j1 + AFAR shr BLOCK)) for (bi in (i0 - AFAR shr BLOCK)..(i1 + AFAR shr BLOCK)) for (far in longs(by, bi, bj))
				if (far.i !in i0 - 1..i1 + 1 || far.j !in j0 - 1..j1 + 1) near(far.i, far.j)
		}
	}

	/** Where [it] first crosses [by] (its spring at [x], [z] from its, turned if [sign]'s −1), if before [most] of its way: how much of its, and of the other's. */
	private fun crossing(it: Channel, by: Channel, x: Double, z: Double, sign: Double, most: Double): DoubleArray? {
		val n = it.xs.size - 1; val m = by.xs.size - 1
		var k = 0
		while (k < n && k < most * n) {
			val ax = it.xs[k]; val az = it.zs[k]; val dx = it.xs[k + 1] - ax; val dz = it.zs[k + 1] - az
			var best = Double.MAX_VALUE; var on = 0.0; var nearest = Double.MAX_VALUE
			var o = 0
			while (o < m) {
				val bx = x + sign * by.xs[o]; val bz = z + sign * by.zs[o]
				val far = sqrt((bx - ax) * (bx - ax) + (bz - az) * (bz - az))
				nearest = min(nearest, far)
				// (None of the next few could reach it.)
				val skip = ((far - it.apart) / by.apart).toInt() - 1
				if (skip > 0) { o += skip; continue }
				val ex = sign * (by.xs[o + 1] - by.xs[o]); val ez = sign * (by.zs[o + 1] - by.zs[o])
				val turn = dx * ez - dz * ex
				if (turn != 0.0) {
					val f = ((bx - ax) * ez - (bz - az) * ex) / turn; val g = ((bx - ax) * dz - (bz - az) * dx) / turn
					if (f in 0.0..1.0 && g in 0.0..1.0 && f < best) { best = f; on = (o + g) / m }
				}
				o++
			}
			if (best <= 1.0) { val at = (k + best) / n; return if (at < most) doubleArrayOf(at, on) else null }
			// (All of it so far off: nor could its next few.)
			k += max(((nearest - by.apart) / it.apart).toInt() - 1, 1)
		}
		return null
	}

	/** Where [channel], own cell [own]'s of the least that have rivers, is under the ground; null: nowhere. */
	private fun under(size: Size, own: Long, channel: Channel): Under? = (channel.under ?: (sunk(size, own, channel) ?: OPEN).also { channel.under = it }).takeIf { it !== OPEN }

	private fun sunk(size: Size, own: Long, it: Channel): Under? {
		if (min(it.wide, it.endWide) < RIVER) return null
		val h = Hash.mix(hash(size.level, (own shr 32).toInt(), (own and 0xffffffffL).toInt()) + 401)
		if (unit(h, 0) >= UNDERS) return null
		val pieces = it.xs.size - 1
		var long = 0.0
		for (k in 0 until pieces) long += sqrt((it.xs[k + 1] - it.xs[k]) * (it.xs[k + 1] - it.xs[k]) + (it.zs[k + 1] - it.zs[k]) * (it.zs[k + 1] - it.zs[k]))
		// (Neither by its spring nor by what it runs into.)
		val reach = (UNDER_LEAST + (UNDER_MOST - UNDER_LEAST) * unit(h, 1)) / long
		if (reach > 0.6) return null
		val from = 0.2 + (0.65 - reach) * unit(h, 2); val to = from + reach
		if (it.level(to) < land.settings.sea + 4.0) return null
		// (Where rock's worn by water: limestone, laid down where it's warm and wet.)
		val here = spring(size, own)
		val middle = (0.5 * (from + to) * pieces).toInt()
		if (!land.karst(here.x + it.xs[middle], here.z + it.zs[middle])) return null
		// (No other river comes into it there, nor by it.)
		var clear = true
		crossed(size, own, it, 0..size.level) { by, x, z, sign, _ ->
			if (!clear || max(by.wide, by.endWide) < RIVER) return@crossed
			val off = UNDER_CLEAR + 0.5 * max(by.wide, by.endWide) + if (by.lake != null) 1.6 * by.lake.half else 0.0
			for (k in (from * pieces).toInt()..min((to * pieces).toInt() + 1, pieces)) for (o in 0 until by.xs.size - 1) {
				val ax = x + sign * by.xs[o]; val az = z + sign * by.zs[o]
				val dx = sign * (by.xs[o + 1] - by.xs[o]); val dz = sign * (by.zs[o + 1] - by.zs[o])
				val t = (((it.xs[k] - ax) * dx + (it.zs[k] - az) * dz) / (dx * dx + dz * dz + 1e-9)).coerceIn(0.0, 1.0)
				val ox = it.xs[k] - ax - t * dx; val oz = it.zs[k] - az - t * dz
				if (ox * ox + oz * oz < off * off) { clear = false; return@crossed }
			}
		}
		if (!clear) return null
		// (In a valley with sides to it, both ways, or what fills that across would stand there by itself.)
		val q = Query(); val country = Land.Country()
		for (n in 0..4) {
			val at = from + (to - from) * n / 4.0
			val k = min((at * pieces).toInt(), pieces - 1); val f = at * pieces - k
			val dx = it.xs[k + 1] - it.xs[k]; val dz = it.zs[k + 1] - it.zs[k]; val d = sqrt(dx * dx + dz * dz)
			val x = here.x + it.xs[k] + f * dx; val z = here.z + it.zs[k] + f * dz
			for (side in -1..1 step 2) {
				val px = x - side * dz / d * UNDER_SIDE; val pz = z + side * dx / d * UNDER_SIDE
				land.country(px, pz, country)
				ask(px, pz, country, size.level + 1, q)
				if (q.floor + max(min(country.summit, q.held) - q.floor, 0.0) * q.evened < it.level(at) + UNDER_VALLEY) return null
			}
		}
		return Under(from, to, long)
	}

	/** The streams that go under the ground whose springs are by ([x], [z]), for looking for them. */
	fun unders(x: Double, z: Double): List<Land.Sunk> {
		val size = sizes[2]
		val ci = floor(x / size.cell).toInt(); val cj = floor(z / size.cell).toInt()
		val found = ArrayList<Land.Sunk>()
		for (j in cj - 1..cj + 1) for (i in ci - 1..ci + 1) {
			val o = size.own(i, j); val own = o and 1L.inv()
			val it = channel(size, own) ?: continue
			val under = under(size, own, it) ?: continue
			val from = spring(size, own); val sign = if (o and 1L != 0L) -1.0 else 1.0
			val x0 = there(size, i, j, from.x, o, true); val z0 = there(size, i, j, from.z, o, false)
			val pieces = it.xs.size - 1
			fun on(at: Double, of: DoubleArray): Double { val k = min((at * pieces).toInt(), pieces - 1); return of[k] + (of[k + 1] - of[k]) * (at * pieces - k) }
			found += Land.Sunk(x0 + sign * on(under.from, it.xs), z0 + sign * on(under.from, it.zs), it.level(under.from), x0 + sign * on(under.to, it.xs), z0 + sign * on(under.to, it.zs), it.level(under.to))
		}
		return found
	}

	/** Of [n] rivers whose channels are of size [level], any there are, how many cross another, not run into it (for tests). */
	fun crossings(level: Int, n: Int, seed: Int): Int {
		val size = sizes[level]; val random = Random(seed)
		var rivers = 0; var crossed = 0
		while (rivers < n) {
			val own = size.own(random.nextInt(size.cells), random.nextInt(size.cells)) and 1L.inv()
			val it = channel(size, own) ?: continue
			if (max(it.wide, it.endWide) < RIVER) continue
			rivers++
			var hit = false
			for (k in 0..level) crossed(size, own, it, k..k) { by, x, z, sign, cell ->
				val other = if (k == level) channel(size, cell) else by
				if (other != null && max(other.wide, other.endWide) >= RIVER) crossing(it, other, x, z, sign, 1.0 - ENDS / (it.xs.size - 1.0))?.let { (_, on) -> if (on in 0.01..0.99) hit = true }
			}
			if (hit) crossed++
		}
		return crossed
	}

	/** Own cell [own]'s channel, but for others of its size it'd cross. */
	private fun course(size: Size, own: Long): Channel? = kept(size.courses, own) { alone(size, own)?.let { if (size.level in 1..2 && CUTS) met(size, own, it, false) else it } }

	/** Own cell [own]'s channel, but for any others it'd cross. */
	private fun alone(size: Size, own: Long): Channel? {
		val here = spring(size, own)
		if (here.sea) return null
		val i = (own shr 32).toInt(); val j = ((own and 0xffffffffL) shr 1).toInt()
		if (size.level == 0) {
			val g = great
			val k = g.index(own)
			val o = g.next[k]
			if (o < 0) return null
			for (dj in -1..1) for (di in -1..1) {
				val by = size.own(i + di, j + dj)
				if (g.index(by) != o || di == 0 && dj == 0) continue
				val x = there(size, i + di, j + dj, g.x[o], by, true) - here.x; val z = there(size, i + di, j + dj, g.z[o], by, false) - here.z
				// (Into the next one the way that runs.)
				val way = toNext(o)
				val sign = if (by and 1L != 0L) -1.0 else 1.0
				return bends(size, own, x, z, way[0] * sign, way[1] * sign, 2 * g.flow[k] > g.flow[o] - 1, g.top[k], g.top[o], g.down[k], g.down[o],
					wide(0, g.flow[k]), wide(0, if (g.sea[o] || g.sink[o]) g.flow[k] + 1 else g.flow[o]), 0.0,
					// (One lake to a meeting of rivers, up the greatest of them; all that end in the same one, in all of it.)
					when {
						g.sea[o] -> null
						g.sink[o] -> lake(size, by and 1L.inv(), sqrt(x * x + z * z), true)
						2 * g.flow[k] > g.flow[o] - 1 -> lake(size, own, sqrt(x * x + z * z), false)
						else -> null
					})
			}
			return null
		}
		val flow = if (size.level <= 2) flow(size, own) else 1
		val wide = wide(size.level, flow)
		// (The least widen from nothing; what a river may run into is one from its spring, or that river'd end there.)
		val from = if (flow == 1 && size.level > 1) 0.0 else wide
		// (Where one starts it's high up the side of its valley; lower down it's cut to that's floor.)
		val high = here.floor + here.left * if (size.level > 2) 0.0 else if (flow == 1) HEAD else HEAD / 3.0
		val head = if (flow == 1) TIP[size.level] * here.left else 0.0
		val to = join(size, own)
		if (to[0] == 0 && to[1] == 0) {
			// (Or it's in a lake.)
			if (here.off == Double.MAX_VALUE || here.off <= 0.0) return null
			// (The least, always dry, just aren't if they'd run farther than they're looked for.)
			if (size.level > 2 && here.off > 1.7 * size.cell) return null
			val long = here.off
			return bends(size, own, here.toX - here.x, here.toZ - here.z, here.runX, here.runZ, false, max(high, here.toLevel), here.toLevel, here.toDown + ALONG * long, here.toDown, from, wide, head, null)
		}
		val by = size.own(i + to[0], j + to[1])
		val next = by and 1L.inv()
		val there = spring(size, next)
		val x = there(size, i + to[0], j + to[1], there.x, by, true) - here.x
		val z = there(size, i + to[0], j + to[1], there.z, by, false) - here.z
		val on = if (there.sea) null else course(size, next)
		val end = if (there.sea) land.settings.sea else on?.top ?: there.floor
		val down = if (there.sea) 0.0 else on?.down ?: there.way
		val endWide = if (there.sea || size.level > 2) wide else wide(size.level, flow(size, next))
		val sign = if (by and 1L != 0L) -1.0 else 1.0
		val runs = if (on == null) doubleArrayOf(0.0, 0.0) else doubleArrayOf(on.xs[1] * sign, on.zs[1] * sign)
		val main = !there.sea && size.level <= 2 && 2 * flow > flow(size, next) - 1
		return bends(size, own, x, z, runs[0], runs[1], main, max(high, end), end, down + ALONG * sqrt(x * x + z * z), down, from, endWide, head,
			if (size.level == 1 && main && on != null) lake(size, own, sqrt(x * x + z * z), false) else null)
	}

	/** The lake at the end of own cell [own]'s channel, [long] as it is, if it has one; or the [last] water of the rivers that end there. */
	private fun lake(size: Size, own: Long, long: Double, last: Boolean): Lake? {
		val h = Hash.mix(hash(size.level, (own shr 32).toInt(), (own and 0xffffffffL).toInt()) + 191)
		if (!last && unit(h, 1) >= LAKES[size.level]) return null
		val big = unit(h, 2)
		val half = LAKE_LEAST[size.level] + (LAKE_MOST[size.level] - LAKE_LEAST[size.level]) * big * big
		val reach = half * (if (last) 1.2 else 2.4 + 4.6 * unit(h, 3))
		return Lake(max(1.0 - reach / long, 0.45), min(half, 0.21 * long), last, h)
	}

	/** A channel from its spring to ([x], [z]) from it, coming into there the way ([runX], [runZ]) (0, 0: any), and winding to either side between. */
	private fun bends(size: Size, own: Long, x: Double, z: Double, runX: Double, runZ: Double, main: Boolean, top: Double, end: Double, down: Double, endDown: Double, wide: Double, endWide: Double, head: Double, lake: Lake?): Channel {
		val n = POINTS[size.level]
		val xs = DoubleArray(n + 1); val zs = DoubleArray(n + 1)
		val h = Hash.mix(hash(size.level, (own shr 32).toInt(), (own and 0xffffffffL).toInt()) + 77)
		val long = sqrt(x * x + z * z)
		val run = sqrt(runX * runX + runZ * runZ)
		// (The main one runs on into what it meets; a lesser comes in from the side, or the two would run side by side.)
		val turn = if (run <= 0.0) 0.0 else if (main) 1.0 else ASIDE
		val ex = if (turn != 0.0) x + (runX / run * long - x) * turn else x
		val ez = if (turn != 0.0) z + (runZ / run * long - z) * turn else z
		for (k in 0..n) {
			val t = k.toDouble() / n
			val t2 = t * t; val t3 = t2 * t
			val a = t3 - 2.0 * t2 + t; val b = 3.0 * t2 - 2.0 * t3; val c = t3 - t2
			// (Its windings: none at either end, so what meets there meets smoothly.)
			var off = 0.0
			var by = 0.075; var turns = 1.6
			for (m in 0 until WINDS[size.level]) {
				off += by * (0.5 + unit(h, 2 * m)) * sin(PI * 2.0 * (turns * t + unit(h, 2 * m + 1)))
				by *= 0.44; turns *= 2.2
			}
			off *= min(1.0, 12.0 * t2 * (1.0 - t) * (1.0 - t) * 1.4)
			xs[k] = x * a + x * b + ex * c - z * off
			zs[k] = z * a + z * b + ez * c + x * off
		}
		return Channel(xs, zs, top, end, down, endDown, wide, endWide, head, lake)
	}

	/** What's at ([x], [z]), of [country], with channels of the first [levels] sizes, into [q]; looked at every [every] blocks, a river's drawn no narrower than half that, up to three times its own width. */
	fun ask(x: Double, z: Double, country: Land.Country, levels: Int, q: Query, every: Double = 1.0) {
		val last = sizes[levels - 1]
		val reach = REACH * last.cell
		// (No side steeper than its rock holds, up from any of the wider channels: as far off as that could matter.)
		val steep = STEEP * (1.0 + 1.2 * country.table + 0.4 * country.range)
		val above = max(max(country.summit - land.settings.sea, 0.0) / steep, if (q.plateau > 0.0) CANYON else 0.0)
		q.canyon = Double.MAX_VALUE
		var held = Double.MAX_VALUE
		q.count = 0; q.way = Double.MAX_VALUE; q.off = Double.MAX_VALUE; q.wet = Double.MAX_VALUE; q.bank = 0.0; q.apart = reach; q.shore = Land.FAR; q.lake = false; q.glaciers = 0; q.under = Double.MAX_VALUE
		q.valley = country.low
		var bank = 0.0
		var lowest = Double.MAX_VALUE
		for (n in 0 until levels) {
			val size = sizes[n]
			val seen = if (n <= 2) max(reach, above) else reach
			val ci = floor(x / size.cell).toInt(); val cj = floor(z / size.cell).toInt()
			var near = Double.MAX_VALUE
			val round = round(size, ci, cj, q)
			for (r in 0 until round.count) {
				val channel = round.channels[r] as Channel
				val sign = round.sign[r]
				// (From its spring, turned as it is.)
				val px = (x - round.x[r]) * sign
				val pz = (z - round.z[r]) * sign
				val outX = max(max(channel.x0 - px, px - channel.x1), 0.0); val outZ = max(max(channel.z0 - pz, pz - channel.z1), 0.0)
				// (From a lake's shore, not its middle: at most so far out.)
				val most = seen + if (channel.lake == null) 0.0 else 1.6 * channel.lake.half
				if (outX * outX + outZ * outZ > most * most) continue
				var best = Double.MAX_VALUE; var at = 0.0; var bx = 0.0; var bz = 0.0; var on = 0
				val pieces = channel.xs.size - 1
				var k = 0
				while (k < pieces) {
					val ax = channel.xs[k]; val az = channel.zs[k]
					val far = sqrt((px - ax) * (px - ax) + (pz - az) * (pz - az))
					// (None of the next few could be nearer.)
					val skip = ((far - min(sqrt(best), most)) / channel.apart).toInt() - 1
					if (skip > 0) { k += skip; continue }
					val dx = channel.xs[k + 1] - ax; val dz = channel.zs[k + 1] - az
					val t = (((px - ax) * dx + (pz - az) * dz) / (dx * dx + dz * dz + 1e-9)).coerceIn(0.0, 1.0)
					val ox = ax + t * dx; val oz = az + t * dz
					val d = (px - ox) * (px - ox) + (pz - oz) * (pz - oz)
					if (d < best) { best = d; at = (k + t) / pieces; bx = ox; bz = oz; on = k }
					k++
				}
				val d = sqrt(best)
				if (d > most) continue
				// (A lake: rounds all down its reach, the shore of whichever's nearest; so it's nowhere broken, however its channel winds.)
				var shore = d
				val down = channel.down + (channel.endDown - channel.down) * at
				val lake = channel.lake
				if (lake != null) {
					val bays = lake.bays(px, pz)
					var rx = 0.0; var rz = 0.0; var round = 0.0
					for (m in floor(2.0 * lake.from * pieces).toInt()..2 * pieces) {
						val a = m / 2; val b = min(a + m % 2, pieces)
						val ox = 0.5 * (channel.xs[a] + channel.xs[b]); val oz = 0.5 * (channel.zs[a] + channel.zs[b])
						val half = lake.half(0.5 * m / pieces)
						val out = sqrt((px - ox) * (px - ox) + (pz - oz) * (pz - oz)) - bays * half
						if (out < shore) { shore = out; rx = ox; rz = oz; round = half }
					}
					// (By it, not by the river that comes to it: at its level.)
					if (shore < d) {
						at = max(at, lake.from)
						if (shore > 0.0) {
							// (Its shore on the way to it: its bays are otherwise there than here.)
							val off = sqrt((px - rx) * (px - rx) + (pz - rz) * (pz - rz))
							var s = 0.0
							do s += 1.0 / 16 while (s < 1.0 && off * (1.0 - s) > round * lake.bays(px + (rx - px) * s, pz + (rz - pz) * s))
							bx = px + (rx - px) * s; bz = pz + (rz - pz) * s
						}
					}
				}
				val dry = max(shore, 0.0)
				if (dry > seen) continue
				val level = channel.level(at)
				if (n <= 2) held = min(held, level + 1.0 + steep * max(dry - 0.5 * (channel.wide + (channel.endWide - channel.wide) * at) - 2.0, 0.0))
				if (n <= 2 && q.plateau > 0.0) q.canyon = min(q.canyon, canyon(level, dry - 0.5 * (channel.wide + (channel.endWide - channel.wide) * at) + q.jag * (if (n == 2) 0.45 else if (n == 1) 0.8 else 1.0), n, q))
				if (n <= 2 && q.lowest < Double.MAX_VALUE) {
					val long = pieces * channel.apart
					val falls = (channel.level(max(at - 0.03, 0.0)) - channel.level(min(at + 0.03, 1.0))) / (0.06 * long)
					val ice = Ice.glacier(n, level, q.lowest, d, at * long, falls, country.summit - level)
					if (ice != Land.NONE && q.glaciers < q.ices.size) { q.ices[q.glaciers] = ice; q.rivers[q.glaciers++] = level }
				}
				if (dry > reach) continue
				val wide = (0.5 * (channel.wide + (channel.endWide - channel.wide) * at)).let { max(it, min(0.5 * every, 3.0 * it)) }
				if (n <= 1 && dry < near) { near = dry; q.valley = level }
				val under = if (n == 2 && q.unders && wide > 0.8) under(size, round.cells[r], channel) else null
				if (under != null && at > under.from && at < under.to) {
					if (dry < q.under) { q.under = dry; q.underLevel = level; q.underWide = 0.5 * (channel.wide + (channel.endWide - channel.wide) * at); q.underEnd = min(at - under.from, under.to - at) * under.long }
				} else if (wide > 0.8) {
					q.shore = min(q.shore, max(dry - wide, 0.0))
					if (dry < wide) {
						// (Where two are one, the lower's; as deep as the deeper.)
						val deep = 1.4 + min(0.22 * wide, 5.0)
						// (A river's bed is a trough; a lake's shelves on down from its shore.)
						val within = max(-shore, 0.0)
						if (within > 0.0) q.lake = true
						val bed = floor(level) - 1.0 - deep * sqrt(max(0.0, 1.0 - dry * dry / (wide * wide))) - LAKE_DEEPEST * (1.0 - exp(-LAKE_DEEP * within / LAKE_DEEPEST))
						q.bed = if (q.wet == Double.MAX_VALUE) bed else min(q.bed, bed)
						q.wet = min(q.wet, level)
					} else if (dry < wide + 3.0) bank = max(bank, floor(level) + 0.35)
				}
				// (Flat by a river, as wide as it's big and its country low.)
				val plain = max(dry - wide * (1.0 + 2.2 * (1.0 - country.range)), 0.0)
				q.apart = min(q.apart, max(dry - wide, 0.0))
				val k0 = q.count++
				q.offs[k0] = plain; q.tops[k0] = level
				q.runs[0][k0] = dry; q.runs[1][k0] = down
				q.runs[2][k0] = x + (bx - px) * sign; q.runs[3][k0] = z + (bz - pz) * sign
				q.runs[4][k0] = (channel.xs[on + 1] - channel.xs[on]) * sign; q.runs[5][k0] = (channel.zs[on + 1] - channel.zs[on]) * sign
				lowest = min(lowest, level)
			}
		}
		if (q.count == 0) {
			// (No channel by it: a small island, or a hollow.)
			q.way = 1.0e7 + (country.inland - Land.COAST) * 1.0e6
			q.off = Double.MAX_VALUE
			q.floor = country.low + 0.4 * (country.summit - country.low)
		} else q.floor = climb(country, if (levels > 3) min(country.summit, held) else country.summit, levels - 1, last.cell, q)
		q.floor = min(q.floor, held)
		q.held = held
		q.bank = bank
		// (The sizes left out: what the ground comes to in them, on the whole.)
		var left = 1.0
		for (n in levels until SIZES) left *= 1.0 - MEAN * (SHARE[n] + (RANGE_SHARE[n] - SHARE[n]) * country.range)
		q.evened = 1.0 - left
	}

	/** How high a canyon's side stands, [off] from the edge of its river (one of size [n]) at [level]: up in ledges, each a slope of what's fallen under a cliff, the same all along it, to the plateau. */
	private fun canyon(level: Double, off: Double, n: Int, q: Query): Double {
		val out = off - (if (n == 2) 3.0 else 12.0)
		if (out <= 0.0) return level + 1.0 + max(0.1 * off, 0.0)
		// (Even at first; then what's within each ledge's height, most of it at its back.)
		val high = level + 1.0 + out * if (n == 2) 1.5 else if (n == 1) 0.95 else 0.7
		if (high >= q.plateau) return q.plateau
		val at = (high - q.ledges) / LEDGE; val up = at - floor(at)
		val stood = q.ledges + LEDGE * (floor(at) + if (up < 0.8) 0.35 * up / 0.8 else 0.35 + 0.65 * (up - 0.8) / 0.2)
		return max(stood, level + 1.0)
	}

	/** How high the ground is by [q]'s channels: the least any of them has it, each climbing from its own height toward [summit], a [level]'s share of the way a cell from it. */
	private fun climb(country: Land.Country, summit: Double, level: Int, cell: Double, q: Query): Double {
		// (The least of them deeper cut in some country than other.)
		val share = (SHARE[level] + (RANGE_SHARE[level] - SHARE[level]) * country.range) * if (level >= 3) 0.55 + 0.9 * country.soft else 1.0
		val table = country.table
		val wide = (WIDE + (RANGE_WIDE - WIDE) * country.range) * cell
		val end = 0.95 * (REACH * cell / wide - 1.0)
		// (Farther from any than that, up to its summit: soon, or in a range late, so there's height left for its lesser valleys to be cut in; but always by where it's looked for no more ([REACH]).)
		val open = 1.0 - 0.93 * min(1.7 * country.range + 0.75 * country.hills * (1.0 - country.table), 1.0)
		var least = Double.MAX_VALUE
		var from = 0
		for (k in 0 until q.count) {
			val t = q.offs[k] / wide
			val top = q.tops[k]
			val left = max(summit - top, 0.0)
			val c = min(t, 1.0)
			// (A mountain's side is straight; a hill's rounded; a table's a cliff, then flat.)
			val round = c * c * (3.0 - 2.0 * c)
			val steep = 1.0 - (1.0 - c) * (1.0 - c) * (1.0 - c)
			val shape = (country.range * c * (0.45 + 0.55 * c) + (1.0 - country.range) * round).let { it + (steep - it) * table }
			val up = top + left * share * shape + max(t - 1.0, 0.0).let { far -> (2.0 + left) * (open * far + (1.0 - open) * (far / end) * (far / end) * (far / end)) }
			// (Level with another, as over a flat: whichever's the less way to the sea.)
			if (up < least || up == least && q.runs[0][k] + q.runs[1][k] < q.runs[0][from] + q.runs[1][from]) { least = up; from = k }
		}
		least = min(least, max(country.low + (summit - country.low) * (1.0 + (RANGE_MOST[level] - 1.0) * country.range), q.tops[from]))
		q.level = q.tops[from]
		q.off = q.runs[0][from]; q.down = q.runs[1][from]; q.x = q.runs[2][from]; q.z = q.runs[3][from]; q.runX = q.runs[4][from]; q.runZ = q.runs[5][from]
		q.way = q.off + q.down
		return least
	}

	private companion object {
		/** The furthest from its river a canyon's edge is; and how high each of its ledges is (blocks). */
		private const val CANYON = 260.0
		private const val LEDGE = 19.0

		/** The great rivers' cells (blocks), and how many sizes there are, each a quarter the last. */
		const val WIDEST = 8192.0
		const val SIZES = 5

		/** How much of what's left to its summit the ground climbs from each size's channels, and how much of that it comes to on the whole. */
		val SHARE = doubleArrayOf(0.12, 0.3, 0.62, 0.5, 0.22)
		const val MEAN = 0.5

		/** The same in a range, where most of the height is cut by its middling valleys; and how much of the way up to its summit the ground's left to come there, far from each size's: so there's height for the lesser to be cut in, not a flat upland. */
		val RANGE_SHARE = doubleArrayOf(0.1, 0.2, 0.7, 0.7, 0.3)
		val RANGE_MOST = doubleArrayOf(0.12, 0.25, 0.75, 0.95, 1.0)

		/** How many points each size's bends are made of, and in how many sizes they wind. */
		val POINTS = intArrayOf(224, 72, 28, 10, 6)
		val WINDS = intArrayOf(4, 3, 2, 1, 1)

		/** How much of the way up to its summit from its valley's floor a channel starts. */
		const val HEAD = 0.2

		/** How much further up than that the head of its valley comes, over how much of the channel; and how far a lesser channel turns to run along with what it meets (away from it: it comes in the more across). */
		val TIP = doubleArrayOf(0.0, 0.2, 0.4, 0.0, 0.0)
		const val HEAD_LONG = 0.45
		const val ASIDE = -0.35

		/** How many of each size's meetings of rivers have a lake over them; how wide from its middle one is (blocks), at least and at most; how steeply its bed goes down from its shore, and how deep at most. */
		val LAKES = doubleArrayOf(0.5, 0.25)
		val LAKE_LEAST = doubleArrayOf(70.0, 28.0)
		val LAKE_MOST = doubleArrayOf(520.0, 150.0)
		const val LAKE_DEEP = 0.22
		const val LAKE_DEEPEST = 22.0

		/** How far inland a dry place is that a great river may end in, and how many such do. */
		const val SINK_INLAND = 0.25
		const val SINKS = 0.09

		/** How far (cells) a place looks for channels; from how far off one's climbed all the way from, and in a range; and from how near a spring runs straight to a wider one. */
		const val REACH = 1.6
		const val WIDE = 0.6
		const val RANGE_WIDE = 0.47
		const val NEAR = 0.9

		/** How much less it is to go along a channel than to one: tributaries slant into it, the way it runs. */
		const val ALONG = 0.45

		/** How much height a block nearer the sea is worth to water choosing where to run; and the most channels there could be by a place, of each size and in all. */
		const val DOWN = 0.02
		const val ROUND = 64
		const val MOST = ROUND * SIZES

		/** How many cells off a channel's spring may be that comes by here: as far as one runs to a wider one ([REACH] of its cells, four of these), and winds; and the blocks of cells those are kept by (4 a side). */
		const val AFAR = 7
		/** How many of its last pieces a channel may meet another in: that's where it runs into it. */
		const val ENDS = 1.5

		/** The least width of a channel with a river in it. */
		const val RIVER = 1.7

		/** How many of the least rivers go under the ground, of those that could; how long for (blocks); how far from any other river; and how much higher than it the ground is, so far to either side. */
		const val UNDERS = 0.8
		const val UNDER_LEAST = 90.0
		const val UNDER_MOST = 260.0
		const val UNDER_CLEAR = 45.0
		const val UNDER_SIDE = 42.0
		const val UNDER_VALLEY = 17.0
		private val OPEN = Under(0.0, 0.0, 0.0)
		val CUTS = System.getProperty("cuts", "true").toBoolean()
		const val BLOCK = 2

		/** The steepest a great river runs. */
		const val STEEPEST = 0.004

		/** How steep a hill's side stands at most (blocks up a block). */
		const val STEEP = 0.9

		const val KEPT_BITS = 15
		const val KEPT = 1 shl KEPT_BITS
		val STAY = IntArray(2)
	}
}
