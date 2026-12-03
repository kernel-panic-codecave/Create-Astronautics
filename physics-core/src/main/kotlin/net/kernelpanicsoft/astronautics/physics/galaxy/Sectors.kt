package net.kernelpanicsoft.astronautics.physics.galaxy

import java.lang.Math.floorDiv
import java.lang.Math.floorMod
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * A galaxy's sectors: cubes of [CELLS] cells a side (in the galaxy's frame at time 0, where stars' guiding centres are),
 * the named regions it's divided into.
 *
 * Names ([Names]: words, read back exactly): a sector's is a word, unique in the galaxy, and a tag for what it's like
 * ("Kandor Expanse", "Velathorin Reach"); a star's is a word unique in its sector ("Velaris"), its number
 * among the sector's stars (counted cell by cell, [Galaxy.cellCount]) scrambled, as short as the sector's count allows.
 * A star's full name, "Velaris, Kandor Expanse", finds it anywhere ([parse], [star]).
 */
class Sectors(private val galaxy: Galaxy) {
	/** A sector's side, light years. */
	val size: Double = galaxy.cellSize * CELLS

	// (The named sectors: a box round the centre holding all but a ten-thousandth of the stars (the shape's own samples:
	// a thin disk's box is flat, so its names stay short), a sector of margin; beyond it, numbered. Measured the first
	// time a name's wanted (a galaxy's worker thread, not whoever made the galaxy: it's a few hundred milliseconds).)
	private class Naming(val across: Int, val upward: Int, seed: Long) {
		val sideAcross = 2L * across + 1
		val sideUp = 2L * upward + 1
		val wordSyllables: Int = Names.syllablesFor(sideAcross * sideUp * sideAcross)
		val names = Permutation(Hash.of(seed, 0x5EC7L), Names.capacity(wordSyllables))
	}

	private val namingLazy = lazy {
		val random = SeededRandom(Hash.of(galaxy.seed, 0xB0BL))
		val out = DoubleArray(4)
		val plane = DoubleArray(SAMPLES)
		val height = DoubleArray(SAMPLES)
		for (n in 0 until SAMPLES) {
			galaxy.shape.sample(random, out)
			plane[n] = maxOf(abs(out[0]), abs(out[2]))
			height[n] = abs(out[1])
		}
		plane.sort()
		height.sort()
		val q = (SAMPLES * 0.9999).toInt()
		Naming(ceil(plane[q] * galaxy.radius / size).toInt() + 1, ceil(height[q] * galaxy.radius / size).toInt() + 1, galaxy.seed)
	}
	private val naming: Naming by namingLazy

	/** Whether the names are measured yet (asking for one before then measures them, which takes a while). */
	val namesReady: Boolean get() = namingLazy.isInitialized()

	/** Measures the names now (call it on a worker thread as the galaxy's made, so nothing waits for them later). */
	fun prepareNames() {
		naming
	}

	/** Sector ([sx], [sy], [sz])'s name: its word or two, then its tag. */
	fun name(sx: Int, sy: Int, sz: Int): String {
		val n = naming
		if (abs(sx) > n.across || abs(sz) > n.across || abs(sy) > n.upward) return "Outer Dark $sx.$sy.$sz"
		val index = ((sx + n.across).toLong() * n.sideUp + (sy + n.upward)) * n.sideAcross + (sz + n.across)
		return "${Names.encode(n.names.forward(index), n.wordSyllables)} ${tag(sx, sy, sz)}"
	}

	/** The sector named [text] ([name]'s, its tag optional, case ignored), or null. */
	fun parse(text: String): IntArray? {
		val trimmed = text.trim()
		Regex("(?i)outer dark (-?\\d+)\\.(-?\\d+)\\.(-?\\d+)").matchEntire(trimmed)?.let { m -> return IntArray(3) { m.groupValues[it + 1].toInt() } }
		val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
		if (words.isNotEmpty() && TAGS.any { it.equals(words.last(), true) }) words.removeAt(words.size - 1)
		if (words.size != 1) return null
		val n = naming
		val index = n.names.backward(Names.decode(words[0], n.wordSyllables) ?: return null) ?: return null
		if (index >= n.sideAcross * n.sideUp * n.sideAcross) return null
		return intArrayOf((index / (n.sideUp * n.sideAcross)).toInt() - n.across, ((index / n.sideAcross) % n.sideUp).toInt() - n.upward,
			(index % n.sideAcross).toInt() - n.across)
	}

	/**
	 * Sector ([sx], [sy], [sz])'s tag, by what it's like (at time 0): the core; off the plane, the deep; at the rim, the
	 * verge; on an arm's crest, a reach; else open disk. The tag only describes: names are unique without it.
	 */
	fun tag(sx: Int, sy: Int, sz: Int): String {
		val c = centre(sx, sy, sz)
		val r = galaxy.radius
		val rho = sqrt(c[0] * c[0] + c[2] * c[2]) / r
		val height = abs(c[1]) / r
		val youth = galaxy.shape.youth(c[0] / r, c[1] / r, c[2] / r)
		val pick = Hash.of(galaxy.seed, 0x7A6L, sx.toLong(), sy.toLong(), sz.toLong()).let { (it ushr 33).toInt() }
		val kind = if (rho < 0.08 && height < 0.06) CORE else if (height > 0.06 || rho > 1.1) DEEP else if (rho > 0.85) VERGE
			else if (youth > 0.55) REACH else DISK
		return kind[pick % kind.size]
	}

	/** Star [id]'s sector (home's: where it is at time 0). */
	fun of(id: Long): IntArray {
		if (id == StarId.HOME) return galaxy.position(galaxy.home, 0.0).let { at(it[0], it[1], it[2]) }
		return intArrayOf(floorDiv(StarId.cellX(id), CELLS), floorDiv(StarId.cellY(id), CELLS), floorDiv(StarId.cellZ(id), CELLS))
	}

	// Each sector's stars counted cell by cell (cells in order x, y, z), as running totals: a star's number in its
	// sector, and back. Cached.
	private val counts = ConcurrentHashMap<Long, IntArray>()

	private fun totals(sx: Int, sy: Int, sz: Int): IntArray {
		val key = StarId.of(sx, sy, sz, 0)
		counts[key]?.let { return it }
		val running = IntArray(CELLS * CELLS * CELLS + 1)
		var n = 0
		for (i in 0 until CELLS) for (j in 0 until CELLS) for (k in 0 until CELLS) {
			running[(i * CELLS + j) * CELLS + k] = n
			n += galaxy.cellCount(sx * CELLS + i, sy * CELLS + j, sz * CELLS + k)
		}
		running[running.size - 1] = n
		if (counts.size > 4096) counts.clear()
		counts[key] = running
		return running
	}

	/** How many stars sector ([sx], [sy], [sz]) holds, exactly (home aside). */
	fun count(sx: Int, sy: Int, sz: Int): Int = totals(sx, sy, sz).last()

	// The sector's star names: the shortest words its count allows, its own scrambling.
	private fun starWords(sx: Int, sy: Int, sz: Int, total: Int): Pair<Int, Permutation> {
		val syllables = Names.syllablesFor(total.toLong())
		return syllables to Permutation(Hash.of(galaxy.seed, 0x57A6L, sx.toLong(), sy.toLong(), sz.toLong()), Names.capacity(syllables))
	}

	/** Star [id]'s name within its sector: a word. */
	fun starName(id: Long): String {
		if (id == StarId.HOME) return "Sol"
		val (sx, sy, sz) = of(id)
		val running = totals(sx, sy, sz)
		val cell = (floorMod(StarId.cellX(id), CELLS) * CELLS + floorMod(StarId.cellY(id), CELLS)) * CELLS + floorMod(StarId.cellZ(id), CELLS)
		val number = running[cell] + StarId.index(id)
		val (syllables, permutation) = starWords(sx, sy, sz, running.last())
		return Names.encode(permutation.forward(number.toLong()), syllables)
	}

	/** The star of sector ([sx], [sy], [sz]) named [name] ([starName]'s), as an id, or null. */
	fun star(sx: Int, sy: Int, sz: Int, name: String): Long? {
		if (name.trim().equals("sol", true)) return StarId.HOME
		val running = totals(sx, sy, sz)
		val total = running.last()
		val (syllables, permutation) = starWords(sx, sy, sz, total)
		val number = permutation.backward(Names.decode(name, syllables) ?: return null) ?: return null
		if (number >= total) return null
		// (Its cell: the last whose running total is at most its number.)
		var lo = 0
		var hi = running.size - 2
		while (lo < hi) {
			val mid = (lo + hi + 1) / 2
			if (running[mid] <= number) lo = mid else hi = mid - 1
		}
		val i = lo / (CELLS * CELLS)
		val j = (lo / CELLS) % CELLS
		val k = lo % CELLS
		return StarId.of(sx * CELLS + i, sy * CELLS + j, sz * CELLS + k, (number - running[lo]).toInt())
	}

	/** Every star of sector ([sx], [sy], [sz]): its cells' (generated, or from the galaxy's cache), and home if it's here. */
	fun stars(sx: Int, sy: Int, sz: Int): List<Star> {
		val out = ArrayList<Star>()
		for (i in 0 until CELLS) for (j in 0 until CELLS) for (k in 0 until CELLS) out += galaxy.cell(sx * CELLS + i, sy * CELLS + j, sz * CELLS + k)
		if (of(StarId.HOME).contentEquals(intArrayOf(sx, sy, sz))) out += galaxy.home
		return out
	}

	/** Sector ([sx], [sy], [sz])'s centre, light years (at time 0). */
	fun centre(sx: Int, sy: Int, sz: Int): DoubleArray = doubleArrayOf((sx + 0.5) * size, (sy + 0.5) * size, (sz + 0.5) * size)

	/** The sector holding place ([x], [y], [z]) (at time 0). */
	fun at(x: Double, y: Double, z: Double): IntArray = intArrayOf(floor(x / size).toInt(), floor(y / size).toInt(), floor(z / size).toInt())

	/** About how many stars sector ([sx], [sy], [sz]) holds, and how young they are (0 old, 1 young): its density sampled. */
	fun summary(sx: Int, sy: Int, sz: Int): DoubleArray {
		var stars = 0.0
		var young = 0.0
		val r = galaxy.radius
		for (i in 0 until 4) for (j in 0 until 4) for (k in 0 until 4) {
			val x = (sx + (i + 0.5) / 4) * size
			val y = (sy + (j + 0.5) / 4) * size
			val z = (sz + (k + 0.5) / 4) * size
			val d = galaxy.density(x, y, z)
			stars += d
			young += d * galaxy.shape.youth(x / r, y / r, z / r)
		}
		return doubleArrayOf(stars / 64.0 * size * size * size, if (stars > 0.0) young / stars else 0.0)
	}

	companion object {
		/** A sector's side, in cells. */
		const val CELLS = 32

		/** The shape's samples measuring the named box. */
		private const val SAMPLES = 200_000

		private val CORE = listOf("Core", "Heart", "Cluster")
		private val DEEP = listOf("Deep", "Wastes", "Void", "Dark")
		private val VERGE = listOf("Verge", "Rim", "Fringe")
		private val REACH = listOf("Reach", "Drift", "Shoals", "Veil")
		private val DISK = listOf("Expanse", "March", "Fields", "Basin", "Crossing")

		/** Every tag a sector name may end in. */
		val TAGS: List<String> = CORE + DEEP + VERGE + REACH + DISK
	}
}
