package net.kernelpanicsoft.astronautics.physics.galaxy

import java.lang.Math.floorDiv
import java.util.concurrent.ConcurrentHashMap

/** A natural wormhole joining stars [a] and [b] (ids); [id] names it (its link sector's key). */
class WormholeLink(val id: Long, val a: Long, val b: Long) {
	/** The star at the other end from [star]. */
	fun other(star: Long): Long = if (star == a) b else a
}

/**
 * A galaxy's natural wormholes. Space is cut into link sectors of [SECTOR_CELLS] cells a side (in the galaxy's frame at
 * time 0, where stars' guiding centres are). Each sector holds a link with chance [CHANCE], to a partner sector within
 * [REACH] sectors (one off the plane), from a star of its own to a star of the partner's, each picked by the density there.
 * So a star's links are found from its own sector and the sectors round it alone, the same from either end.
 */
class Wormholes(private val galaxy: Galaxy) {
	private val sector: Double get() = galaxy.cellSize * SECTOR_CELLS
	private val links = ConcurrentHashMap<Long, Any>()
	private val none = Any()

	/** The link sector [key] holds, or null. */
	fun link(cx: Int, cy: Int, cz: Int): WormholeLink? {
		val key = sectorKey(cx, cy, cz)
		links[key]?.let { return it as? WormholeLink }
		val made = make(cx, cy, cz)
		if (links.size > 100_000) links.clear()
		links[key] = made ?: none
		return made
	}

	/** Sector ([cx], [cy], [cz])'s partner sector, if it holds a link (cheap: no stars generated). */
	private fun partner(cx: Int, cy: Int, cz: Int): IntArray? {
		val random = SeededRandom(Hash.of(galaxy.seed, 0x7707L, sectorKey(cx, cy, cz)))
		if (!random.chance(CHANCE)) return null
		// (Across the disk's plane as far as REACH, out of it at most one sector: most sectors off the plane are empty.)
		val p = IntArray(3) { if (it == 1) random.nextInt(3) - 1 else random.nextInt(2 * REACH + 1) - REACH }
		if (p[0] == 0 && p[1] == 0 && p[2] == 0) return null
		return intArrayOf(cx + p[0], cy + p[1], cz + p[2])
	}

	private fun make(cx: Int, cy: Int, cz: Int): WormholeLink? {
		val to = partner(cx, cy, cz) ?: return null
		val random = SeededRandom(Hash.of(galaxy.seed, 0x7708L, sectorKey(cx, cy, cz)))
		val a = pick(cx, cy, cz, random) ?: return null
		val b = pick(to[0], to[1], to[2], random) ?: return null
		if (a == b) return null
		return WormholeLink(sectorKey(cx, cy, cz), a, b)
	}

	/**
	 * A star of sector ([cx], [cy], [cz]): a block of its cells picked by the density there (an 8 x 32 x 8 map of it,
	 * a cell fine across the plane, where thin disks hide), then a random cell of that block, the first non-empty
	 * of a few tries.
	 */
	private fun pick(cx: Int, cy: Int, cz: Int, random: SeededRandom): Long? {
		val s = galaxy.cellSize
		val blocks = DoubleArray(8 * SECTOR_CELLS * 8)
		var total = 0.0
		for (i in 0 until 8) for (j in 0 until SECTOR_CELLS) for (k in 0 until 8) {
			val x = (cx * SECTOR_CELLS + (i + 0.5) * SECTOR_CELLS / 8.0) * s
			val y = (cy * SECTOR_CELLS + j + 0.5) * s
			val z = (cz * SECTOR_CELLS + (k + 0.5) * SECTOR_CELLS / 8.0) * s
			total += galaxy.density(x, y, z)
			blocks[(i * SECTOR_CELLS + j) * 8 + k] = total
		}
		if (total <= 0.0) return null
		val across = SECTOR_CELLS / 8
		for (tries in 0 until 16) {
			val u = random.nextDouble() * total
			var lo = 0
			var hi = blocks.size - 1
			while (lo < hi) {
				val mid = (lo + hi) / 2
				if (blocks[mid] < u) lo = mid + 1 else hi = mid
			}
			val i = lo / (SECTOR_CELLS * 8)
			val j = (lo / 8) % SECTOR_CELLS
			val k = lo % 8
			val sx = cx * SECTOR_CELLS + i * across + random.nextInt(across)
			val sy = cy * SECTOR_CELLS + j
			val sz = cz * SECTOR_CELLS + k * across + random.nextInt(across)
			if (sx < -32768 || sx > 32767 || sy < -32768 || sy > 32767 || sz < -32768 || sz > 32767) continue
			val stars = galaxy.cell(sx, sy, sz)
			if (stars.isNotEmpty()) return stars[random.nextInt(stars.size)].id
		}
		return null
	}

	/** The links with an end at [star]. */
	fun of(star: Star): List<WormholeLink> {
		if (star.id == StarId.HOME) return emptyList()
		// (Its sector, by its cell: a link's star is picked from its cells, so the sector is the cell's.)
		val cx = floorDiv(StarId.cellX(star.id), SECTOR_CELLS)
		val cy = floorDiv(StarId.cellY(star.id), SECTOR_CELLS)
		val cz = floorDiv(StarId.cellZ(star.id), SECTOR_CELLS)
		val out = ArrayList<WormholeLink>()
		link(cx, cy, cz)?.takeIf { it.a == star.id || it.b == star.id }?.let(out::add)
		for (i in -REACH..REACH) for (j in -1..1) for (k in -REACH..REACH) {
			if (i == 0 && j == 0 && k == 0) continue
			// (Only sectors whose partner is this one can end here: checked before any star is made.)
			val to = partner(cx + i, cy + j, cz + k) ?: continue
			if (to[0] != cx || to[1] != cy || to[2] != cz) continue
			link(cx + i, cy + j, cz + k)?.takeIf { it.b == star.id }?.let(out::add)
		}
		return out
	}

	private fun sectorKey(cx: Int, cy: Int, cz: Int): Long = Hash.of(cx.toLong(), cy.toLong(), cz.toLong())

	companion object {
		const val SECTOR_CELLS = 32
		const val CHANCE = 0.25
		const val REACH = 2
	}
}
