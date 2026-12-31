package net.kernelpanicsoft.astronautics.physics.galaxy

import net.kernelpanicsoft.astronautics.physics.wormhole.RiftThroat
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A natural wormhole joining stars [a] and [b] (ids); [id] names it (its link sector's key). Its throat's radius is its own to have, or [size]. */
class WormholeLink(val id: Long, val a: Long, val b: Long, size: Double? = null) {
	/** Whether it's a tear, not a throat ([Rift]): the End's are. */
	val torn: Boolean get() = b == StarId.END

	/** The star at the other end from [star]. */
	fun other(star: Long): Long = if (star == a) b else a

	/** Its throat's radius (true blocks), and its tunnel's length. */
	val throat: Double = size ?: SeededRandom(Hash.of(id, 0x7709L)).range(16.0, 40.0)
	val tunnel: Double = throat * SeededRandom(Hash.of(id, 0x770AL)).range(4.0, 10.0)

	/**
	 * Its mouth by [star]'s orbit in [play] (the system's blocks, play seconds): a circle round the primary, somewhat out of
	 * the planets' plane, in one of the gaps between their orbits (each with its body's reach), or outside or inside them all, so none
	 * ever comes near it.
	 */
	fun orbit(play: PlaySystem, star: Long): Conic {
		val end = torn
		val random = SeededRandom(Hash.of(id, 0x770BL, star))
		val taken = play.bodies.mapNotNull { body ->
			val o = body.orbit ?: return@mapNotNull null
			if (body.star < 0 && body.parent !== play.stars[0]) return@mapNotNull null
			val reach = if (body.reach == Double.MAX_VALUE) 0.3 * o.a else body.reach
			o.a * (1.0 - o.e) - 1.5 * reach to o.a * (1.0 + o.e) + 1.5 * reach
		}.sortedBy { it.first }
		val places = ArrayList<Double>()
		var out = 0.0
		for ((inner, outer) in taken) {
			if (out > 0.0 && inner > 1.2 * out) places += sqrt(inner * out)
			out = maxOf(out, outer)
		}
		val most = 0.8 * play.boundary
		// (The home system's: well out past its last planet.)
		if (end) places.clear()
		if (end && out > 0.0) places += minOf(OUTER * out, most) else if (out == 0.0) places += 0.4 * play.boundary else if (1.1 * out < most) places += minOf(1.3 * out, most)
		// (Inside the system: a far companion star's may be past its edge.)
		places.removeIf { it > most }
		val r = if (places.isNotEmpty()) places[random.nextInt(places.size)] else clearest(taken, most)
		val gm = play.stars[0].gm
		val round = random.range(0.0, 2.0 * PI)
		val node = random.range(0.0, 2.0 * PI)
		val tip = random.range(0.2, 0.6)
		fun turned(x: Double, z: Double): DoubleArray {
			val y = z * sin(tip)
			val w = z * cos(tip)
			return doubleArrayOf(x * cos(node) - w * sin(node), y, x * sin(node) + w * cos(node))
		}
		val speed = sqrt(gm / r)
		return Conic(turned(r * cos(round), r * sin(round)), turned(-speed * sin(round), speed * cos(round)), gm, 0.0)
	}

	/**
	 * The rocks round its mouth by [star], a mouth [mouth] blocks in radius: ice past where the star lets it last, by its orbit in
	 * [play]. The way in's clear of them, and from above and below the ring's plane there's nothing in it.
	 */
	fun debris(play: PlaySystem, star: Star, mouth: Double): DebrisField {
		val r = DoubleArray(3)
		orbit(play, star.id).at(0.0, r, DoubleArray(3))
		val random = SeededRandom(Hash.of(id, 0x770EL, star.id))
		val icy = sqrt(r.sumOf { it * it }) > play.distance(SNOW * sqrt(star.luminosity))
		return DebrisField.ring(Hash.of(id, 0x770FL, star.id), DEBRIS_IN * mouth, DEBRIS_OUT * mouth, random.range(0.05, 0.5), random.range(0.0, 2.0 * PI), icy)
	}

	private companion object {
		/** Where a mouth's debris begins and ends, in the mouth's radii. */
		const val DEBRIS_IN = 1.6
		const val DEBRIS_OUT = 6.0

		/** How far from a star as bright as the Sun ice lasts (AU). */
		const val SNOW = 2.7

		/** How far out the home system's wormhole goes round, in its last planet's farthest (with its reach). */
		const val OUTER = 1.4
	}
}

/**
 * For a system with no gap in it: the furthest out within [most] that's well clear of every one of [taken] (the bands bodies
 * sweep, inner to outer, each by its own width), or else the clearest there is.
 */
private fun clearest(taken: List<Pair<Double, Double>>, most: Double): Double = (100 downTo 1).map { most * it / 100.0 }.maxBy { r ->
	taken.minOf { (inner, outer) -> maxOf(inner - r, r - outer) / (outer - inner) }.coerceAtMost(0.1)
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

	/**
	 * The home system's own, past its last planet: a tear ([endRift]), bigger than any mouth, and to no star but the End, high over
	 * one of its outer islands ([endPlace]). Always there, whatever the galaxy; not among [near]'s, which join stars.
	 */
	val toTheEnd = WormholeLink(Hash.of(galaxy.seed, 0x770CL), StarId.HOME, StarId.END, END_THROAT)

	/** [toTheEnd]'s shape, the same at both its ends. */
	val endRift = Rift(Hash.of(galaxy.seed, 0x770CL), 2.5 * END_THROAT)

	/** The way through [toTheEnd]: A the Sun's end, B the End's. */
	val endThroat by lazy { RiftThroat(endRift, Hash.of(galaxy.seed, 0x770CL)) }

	/** Which way from the End's main island [toTheEnd]'s mouth is (radians, from x towards z). */
	val endWay: Double = 2.0 * PI * SeededRandom(Hash.of(galaxy.seed, 0x770DL)).nextDouble()

	/** Where in the End [toTheEnd]'s mouth is (blocks): out that way, over an island the game finds there; till it has, as high as over most of them. */
	@Volatile var endPlace: DoubleArray = doubleArrayOf(END_OUT * cos(endWay), END_GROUND + END_UP, END_OUT * sin(endWay))

	/** The rocks round [toTheEnd]'s mouth in the End, [mouth] blocks in radius: nearer in than others', clear of the islands, and nearly level. */
	fun debrisInTheEnd(mouth: Double): DebrisField = SeededRandom(Hash.of(galaxy.seed, 0x7710L)).let {
		DebrisField.ring(Hash.of(galaxy.seed, 0x7711L), 1.6 * mouth, 2.5 * mouth, it.range(0.03, 0.12), it.range(0.0, 2.0 * PI), false, 2200.0)
	}

	/** The links with an end at [star]. */
	fun of(star: Star): List<WormholeLink> {
		if (star.id == StarId.HOME) return listOf(toTheEnd)
		if (star.id == StarId.CORE) return emptyList()
		// (Its sector, by its cell: a link's star is picked from its cells, so the sector is the cell's.)
		val cx = StarId.cellX(star.id).floorDiv(SECTOR_CELLS)
		val cy = StarId.cellY(star.id).floorDiv(SECTOR_CELLS)
		val cz = StarId.cellZ(star.id).floorDiv(SECTOR_CELLS)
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

	/** The links with an end within [range] light years of ([x], [y], [z]) (time 0), each with the star that end's by, the nearest first. */
	fun near(x: Double, y: Double, z: Double, range: Double): List<Pair<WormholeLink, Star>> {
		val centre = doubleArrayOf(x, y, z)
		val lo = IntArray(3) { floor((centre[it] - range) / sector).toInt() - if (it == 1) 1 else REACH }
		val hi = IntArray(3) { ceil((centre[it] + range) / sector).toInt() + if (it == 1) 1 else REACH }
		val out = ArrayList<Triple<WormholeLink, Star, Double>>()
		for (i in lo[0]..hi[0]) for (j in lo[1]..hi[1]) for (k in lo[2]..hi[2]) {
			val link = link(i, j, k) ?: continue
			for (end in longArrayOf(link.a, link.b)) {
				val star = galaxy.star(end) ?: continue
				val at = galaxy.position(star, 0.0)
				val d = sqrt((0..2).sumOf { (at[it] - centre[it]) * (at[it] - centre[it]) })
				if (d <= range) out += Triple(link, star, d)
			}
		}
		return out.sortedBy { it.third }.map { it.first to it.second }
	}

	private fun sectorKey(cx: Int, cy: Int, cz: Int): Long = Hash.of(cx.toLong(), cy.toLong(), cz.toLong())

	companion object {
		const val SECTOR_CELLS = 32
		const val CHANCE = 0.25
		const val REACH = 2

		/** [toTheEnd]'s size, as a throat's (blocks; others' are 16 to 40): its mouth's radius, 2.5 of them, is how far its tear reaches. */
		const val END_THROAT = 48.0

		/** How far from the End's middle its outer islands begin (blocks; its gateways lead there too), how high most of their ground is, and how far over that the tear is: its reach, and as much as a ship needs to stop its fall. */
		const val END_OUT = 1024.0
		const val END_GROUND = 60.0
		const val END_UP = 2.5 * END_THROAT + 80.0
	}
}
