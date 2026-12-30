package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * [play]'s system's [index]th belt as what's in it: a million fields of rocks, each a heap of them ([rocks]) on an orbit of its own
 * round the star ([orbit]), with nothing between. All from the seed, and none reckoned but those asked for: they're in [LANES] lanes
 * across the belt, [SLOTS] to a lane, each somewhere in its own slot. A lane's all go round in the same time, so they stay in
 * order, and which are near a place is known without looking at the rest ([near]).
 */
class BeltFields(val play: PlaySystem, val index: Int) {
	val belt: Belt = play.system.belts[index]

	/** Where it begins and ends (the system's blocks from its star). */
	val inner: Double = play.distance(belt.inner)
	val outer: Double = play.distance(belt.outer)

	private val star = play.system.star
	private val seed = Hash.of(star.id, index.toLong(), 0xBE17L)
	private val gm = play.stars[0].gm

	/** The lanes a planet goes through, or holds things in: nothing's in them. */
	private val swept = play.bodies.filter { it.star < 0 && it.parent === play.stars[0] }.map { body ->
		val o = body.orbit!!
		(o.a * (1.0 - o.e) - 1.5 * body.reach) / (1.0 + STRETCH) to (o.a * (1.0 + o.e) + 1.5 * body.reach) / (1.0 - STRETCH)
	}

	private fun wide(lane: Int): Double = inner + (lane + 0.5) / LANES * (outer - inner)

	/** How far round lane [lane]'s first slot is at time 0, and how fast it goes round (radians, a second). */
	private fun starts(lane: Int): Double = SeededRandom(Hash.of(seed, lane.toLong(), 0x1A4EL)).range(0.0, 2.0 * PI)
	private fun rate(a: Double): Double = sqrt(gm / a) / a

	private class Path(val a: Double, val e: Double, val i: Double, val node: Double, val periapsis: Double, val mean: Double)

	private fun path(id: Long): Path {
		val lane = (id / SLOTS).toInt()
		val random = SeededRandom(Hash.of(seed, id))
		val node = random.range(0.0, 2.0 * PI)
		val periapsis = random.range(0.0, 2.0 * PI)
		val round = starts(lane) + 2.0 * PI * (id % SLOTS + random.range(0.1, 0.9)) / SLOTS
		return Path(wide(lane), random.range(0.0, STRETCH), random.range(0.0, TIP), node, periapsis, round - node - periapsis)
	}

	/** Whether there's a field [id]. */
	fun has(id: Long): Boolean = id in 0 until LANES * SLOTS && wide((id / SLOTS).toInt()).let { a -> swept.none { a > it.first && a < it.second } }

	/** Field [id]'s middle's fall round the star (the system's blocks, play seconds). */
	fun orbit(id: Long): Conic {
		val p = path(id)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val big = KeplerOrbit.eccentricAnomaly(p.mean, p.e)
		val short = sqrt(1.0 - p.e * p.e)
		KeplerOrbit.orient(p.a * (cos(big) - p.e), p.a * short * sin(big), p.i, p.node, p.periapsis, r)
		val speed = rate(p.a) * p.a / (1.0 - p.e * cos(big))
		KeplerOrbit.orient(-speed * sin(big), speed * short * cos(big), p.i, p.node, p.periapsis, v)
		return Conic(r, v, gm, 0.0)
	}

	private fun place(id: Long, t: Double, out: DoubleArray) {
		val p = path(id)
		val big = KeplerOrbit.eccentricAnomaly(p.mean + rate(p.a) * t, p.e)
		KeplerOrbit.orient(p.a * (cos(big) - p.e), p.a * sqrt(1.0 - p.e * p.e) * sin(big), p.i, p.node, p.periapsis, out)
	}

	/** The fields within [reach] of [at] (the system's blocks) at time [t], and how far off each is, the nearest first. */
	fun near(at: DoubleArray, reach: Double, t: Double): List<Pair<Long, Double>> {
		val r = sqrt(at.sumOf { it * it })
		if (r <= reach) return emptyList()
		val from = (r - reach) / (1.0 + STRETCH)
		val to = (r + reach) / (1.0 - STRETCH)
		val flat = sqrt(at[0] * at[0] + at[2] * at[2])
		if (to < inner || from > outer || at[1] > reach + (r + reach) * sin(TIP) || -at[1] > reach + (r + reach) * sin(TIP) || flat <= reach) return emptyList()
		val lane = LANES / (outer - inner)
		// (How far round a place is, east, and how far one may be from where it'd be going round evenly: twice its orbit's stretch, or so; and its lean.)
		val round = atan2(-at[2], at[0])
		val aside = 2.2 * STRETCH + TIP * TIP + asin(reach / flat)
		val slot = 2.0 * PI / SLOTS
		val found = ArrayList<Pair<Long, Double>>()
		val p = DoubleArray(3)
		for (n in floor((from - inner) * lane).toInt().coerceAtLeast(0)..floor((to - inner) * lane).toInt().coerceAtMost(LANES - 1)) {
			if (!has(n * SLOTS.toLong())) continue
			val a = wide(n)
			val turned = rate(a) * t
			val first = starts(n) + (turned - 2.0 * PI * floor(turned / (2.0 * PI)))
			val slots = floor((round - aside - first) / slot).toLong()..floor((round + aside - first) / slot).toLong()
			for (k in if (slots.last - slots.first < SLOTS) slots else 0 until SLOTS.toLong()) {
				val id = n * SLOTS.toLong() + Math.floorMod(k, SLOTS.toLong())
				place(id, t, p)
				val far = sqrt((0..2).sumOf { (p[it] - at[it]) * (p[it] - at[it]) })
				if (far < reach) found += id to far
			}
		}
		return found.sortedBy { it.second }
	}

	/** The field nearest [at] at time [t], looked for farther and farther out; null if the belt's empty. */
	fun nearest(at: DoubleArray, t: Double): Long? {
		// (From somewhere in it, if that's nowhere near.)
		val r = sqrt(at[0] * at[0] + at[2] * at[2])
		val middle = 0.5 * (inner + outer)
		val from = if (r in inner..outer) at else if (r > 0.0) doubleArrayOf(at[0] * middle / r, 0.0, at[2] * middle / r) else doubleArrayOf(middle, 0.0, 0.0)
		var reach = 0.002 * middle
		while (reach < middle) {
			near(from, reach, t).firstOrNull()?.let { return it.first }
			reach *= 2.0
		}
		return null
	}

	/** Field [id]'s rocks. */
	fun rocks(id: Long): DebrisField {
		val random = SeededRandom(Hash.of(seed, id, 0x0C5L))
		return DebrisField.heap(Hash.of(seed, id, 0x0C6L), random.range(SMALL, LARGE), random.range(0.0, 0.6), random.range(0.0, 2.0 * PI), belt.icy)
	}

	companion object {
		const val LANES = 1000
		const val SLOTS = 1000

		/** How stretched their orbits are at the most, and how far they lean (radians). */
		const val STRETCH = 0.02
		const val TIP = 0.03

		/** How high over its plane half of them are, by [TIP]. */
		const val THICK = 0.6

		/** How far a field's rocks go from its middle (true blocks). */
		const val SMALL = 1000.0
		const val LARGE = 2000.0
	}
}
