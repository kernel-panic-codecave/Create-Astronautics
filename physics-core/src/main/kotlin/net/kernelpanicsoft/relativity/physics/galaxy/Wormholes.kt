package net.kernelpanicsoft.relativity.physics.galaxy

import java.lang.Math.floorDiv
import java.util.concurrent.ConcurrentHashMap

/** A natural wormhole joining stars [a] and [b] (ids); [id] names it (its link cell's key). */
class WormholeLink(val id: Long, val a: Long, val b: Long) {
	/** The star at the other end from [star]. */
	fun other(star: Long): Long = if (star == a) b else a
}

/**
 * A galaxy's natural wormholes. Space is cut into link cells of [CELL_SECTORS] sectors a side (in the galaxy's frame at
 * time 0, where stars' guiding centres are). Each cell holds a link with chance [CHANCE], to a partner cell within
 * [REACH] cells (one off the plane), from a star of its own to a star of the partner's, each picked by the density there.
 * So a star's links are found from its own cell and the cells round it alone, the same from either end.
 */
class Wormholes(private val galaxy: Galaxy) {
	private val cell: Double get() = galaxy.sectorSize * CELL_SECTORS
	private val links = ConcurrentHashMap<Long, Any>()
	private val none = Any()

	/** The link cell [key] holds, or null. */
	fun link(cx: Int, cy: Int, cz: Int): WormholeLink? {
		val key = cellKey(cx, cy, cz)
		links[key]?.let { return it as? WormholeLink }
		val made = make(cx, cy, cz)
		if (links.size > 100_000) links.clear()
		links[key] = made ?: none
		return made
	}

	/** Cell ([cx], [cy], [cz])'s partner cell, if it holds a link (cheap: no stars generated). */
	private fun partner(cx: Int, cy: Int, cz: Int): IntArray? {
		val random = SeededRandom(Hash.of(galaxy.seed, 0x7707L, cellKey(cx, cy, cz)))
		if (!random.chance(CHANCE)) return null
		// (Across the disk's plane as far as REACH, out of it at most one cell: most cells off the plane are empty.)
		val p = IntArray(3) { if (it == 1) random.nextInt(3) - 1 else random.nextInt(2 * REACH + 1) - REACH }
		if (p[0] == 0 && p[1] == 0 && p[2] == 0) return null
		return intArrayOf(cx + p[0], cy + p[1], cz + p[2])
	}

	private fun make(cx: Int, cy: Int, cz: Int): WormholeLink? {
		val to = partner(cx, cy, cz) ?: return null
		val random = SeededRandom(Hash.of(galaxy.seed, 0x7708L, cellKey(cx, cy, cz)))
		val a = pick(cx, cy, cz, random) ?: return null
		val b = pick(to[0], to[1], to[2], random) ?: return null
		if (a == b) return null
		return WormholeLink(cellKey(cx, cy, cz), a, b)
	}

	/**
	 * A star of cell ([cx], [cy], [cz]): a block of its sectors picked by the density there (an 8 x 32 x 8 map of it,
	 * a sector fine across the plane, where thin disks hide), then a random sector of that block, the first non-empty
	 * of a few tries.
	 */
	private fun pick(cx: Int, cy: Int, cz: Int, random: SeededRandom): Long? {
		val s = galaxy.sectorSize
		val blocks = DoubleArray(8 * CELL_SECTORS * 8)
		var total = 0.0
		for (i in 0 until 8) for (j in 0 until CELL_SECTORS) for (k in 0 until 8) {
			val x = (cx * CELL_SECTORS + (i + 0.5) * CELL_SECTORS / 8.0) * s
			val y = (cy * CELL_SECTORS + j + 0.5) * s
			val z = (cz * CELL_SECTORS + (k + 0.5) * CELL_SECTORS / 8.0) * s
			total += galaxy.density(x, y, z)
			blocks[(i * CELL_SECTORS + j) * 8 + k] = total
		}
		if (total <= 0.0) return null
		val across = CELL_SECTORS / 8
		for (tries in 0 until 16) {
			val u = random.nextDouble() * total
			var lo = 0
			var hi = blocks.size - 1
			while (lo < hi) {
				val mid = (lo + hi) / 2
				if (blocks[mid] < u) lo = mid + 1 else hi = mid
			}
			val i = lo / (CELL_SECTORS * 8)
			val j = (lo / 8) % CELL_SECTORS
			val k = lo % 8
			val sx = cx * CELL_SECTORS + i * across + random.nextInt(across)
			val sy = cy * CELL_SECTORS + j
			val sz = cz * CELL_SECTORS + k * across + random.nextInt(across)
			if (sx < -32768 || sx > 32767 || sy < -32768 || sy > 32767 || sz < -32768 || sz > 32767) continue
			val stars = galaxy.sector(sx, sy, sz)
			if (stars.isNotEmpty()) return stars[random.nextInt(stars.size)].id
		}
		return null
	}

	/** The links with an end at [star]. */
	fun of(star: Star): List<WormholeLink> {
		if (star.id == StarId.HOME) return emptyList()
		// (Its cell, by its sector: a link's star is picked from its sectors, so the cell is the sector's.)
		val cx = floorDiv(StarId.sectorX(star.id), CELL_SECTORS)
		val cy = floorDiv(StarId.sectorY(star.id), CELL_SECTORS)
		val cz = floorDiv(StarId.sectorZ(star.id), CELL_SECTORS)
		val out = ArrayList<WormholeLink>()
		link(cx, cy, cz)?.takeIf { it.a == star.id || it.b == star.id }?.let(out::add)
		for (i in -REACH..REACH) for (j in -1..1) for (k in -REACH..REACH) {
			if (i == 0 && j == 0 && k == 0) continue
			// (Only cells whose partner is this one can end here: checked before any star is made.)
			val to = partner(cx + i, cy + j, cz + k) ?: continue
			if (to[0] != cx || to[1] != cy || to[2] != cz) continue
			link(cx + i, cy + j, cz + k)?.takeIf { it.b == star.id }?.let(out::add)
		}
		return out
	}

	private fun cellKey(cx: Int, cy: Int, cz: Int): Long = Hash.of(cx.toLong(), cy.toLong(), cz.toLong())

	companion object {
		const val CELL_SECTORS = 32
		const val CHANCE = 0.25
		const val REACH = 2
	}
}
