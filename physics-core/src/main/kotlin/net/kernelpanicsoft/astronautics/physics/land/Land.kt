package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A planet's land as water has worn it (the Realistic world type, docs/space.md): how high the ground is at a place, and
 * what river's there, each worked out from the place alone, so ground asked for a column at a time from orbit is the
 * ground stood on. [side] blocks round, its ground its globe's, folded (GuyouMap); [inland] how far inland a place is (the
 * game's continentalness: sea under [COAST]).
 *
 * It's made from its water up ([Drainage]): rivers, and the valleys and gullies that feed them, in five sizes each a
 * quarter the last. The ground climbs from the nearest of them toward the summits its country would have were none of
 * it worn ([Country.summit]), and where the climbs from two meet there's a crest. So valleys branch, crests run between them, and
 * nothing's a pit: what rain does, without the rain.
 */
class Land(val seed: Long, val side: Int, val settings: Settings, private val aridity: Dry = Dry { _, _ -> false }, val inland: Inland) {
	fun interface Inland { fun at(x: Double, z: Double): Double }

	/** Whether so little rain falls at a place that a river might never leave it. */
	fun interface Dry { fun at(x: Double, z: Double): Boolean }

	internal fun dry(x: Double, z: Double): Boolean = aridity.at(x, z)

	/** [relief]: how high its land stands, of Earth's; whether it's [worn] by water at all; the top of its seas. */
	data class Settings(val relief: Double = 1.0, val worn: Boolean = true, val sea: Double = 63.0, val beds: Beds = Beds(), val volcanoes: Volcanism = Volcanism())

	/**
	 * How many volcanoes it has: of the places there could be one, along its ranges ([arcs]) and elsewhere ([lone]); of its regions of sea, those with a chain of
	 * islands ([chains]); how many on land are [shields], and how big those are ([size]); how many are [active] still, and whether there's water for [lakes] in them.
	 */
	data class Volcanism(val arcs: Double = 0.3, val lone: Double = 0.015, val chains: Double = 0.3, val shields: Double = 0.2, val size: Double = 1.0, val active: Double = 0.4, val lakes: Boolean = true) {
		val none: Boolean get() = arcs <= 0.0 && lone <= 0.0 && chains <= 0.0

		companion object { val NONE = Volcanism(0.0, 0.0, 0.0) }
	}

	/** How its rock's layers lie ([lie]), each over Earth's (1): how [tilt]ed, how [fold]ed everywhere and [crumple]d in its ranges besides, and how [broken] up, as nothing on Earth is (0). */
	data class Beds(val tilt: Double = 1.0, val fold: Double = 1.0, val crumple: Double = 1.0, val broken: Double = 0.0)

	/** What a place's country is, before it's worn. */
	class Country {
		/** How far inland it is; how high its summits stand; how high the lowland is there. */
		var inland = 0.0
		var summit = 0.0
		var low = 0.0

		/** How much of it is mountains, hills, tableland (each 0 to 1). */
		var range = 0.0
		/** How near a range (0 to 1). */
		var foot = 0.0
		var hills = 0.0
		var table = 0.0
		/** How far its summits have come up from the shore (0 to 1). */
		var risen = 0.0
		/** How soft its rock is: how deep its smallest gullies are cut (0 to 1). */
		var soft = 0.0

		/** Which side of its climate's folds it is, −1 to 1 (its biomes' variants). */
		var odd = 0.0
	}

	/** A place: its ground's height (solid below it), its river's top ([NONE] without one), that of the river it's the bank of ([NONE]: of none), what its biomes go by; how much of its country is mountains, and tableland (0 to 1), and how far (blocks) it is from a river, if near one; and whether its river's a lake there. */
	class Place(val height: Double, val water: Double, val bank: Double, val inland: Double, val erosion: Double, val ridges: Double,
		val range: Double, val table: Double, val shore: Double, val lake: Boolean = false, val fire: Fire? = null)

	/** What a volcano makes of a place: [lava] in it up to there ([NONE]: none), how [bare] it is of soil (0 to 1), down to where ([from]) its rock is its own, how far out it is (0 its middle, 1 its foot) and how [old] (0 to 1). */
	class Fire(val lava: Double, val bare: Double, val from: Double, val out: Double, val old: Double)

	val globe = GuyouMap(side / 2.0)
	private val radius = side / (2.0 * PI)
	private val chains = GlobeNoise(seed xor 0x51AB1E)
	private val broken = GlobeNoise(seed xor 0x51AB1F)
	private val hilly = GlobeNoise(seed xor 0x51AB20)
	private val tables = GlobeNoise(seed xor 0x51AB21)
	private val tops = GlobeNoise(seed xor 0x51AB22)
	private val rough = GlobeNoise(seed xor 0x51AB23)
	private val beds = GlobeNoise(seed xor 0x51AB24)
	private val peaks = GlobeNoise(seed xor 0x51AB26)
	private val folds = GlobeNoise(seed xor 0x51AB25)

	internal val drainage = Drainage(this)

	private val volcanoes = Volcanoes(this)

	private class Room { val at = DoubleArray(3); val country = Country(); val query = Drainage.Query(); val volcano = Volcanoes.Query() }
	private val room = ThreadLocal.withInitial { Room() }

	/** The country at ([x], [z]), into [out]. */
	fun country(x: Double, z: Double, out: Country) = country(x, z, room.get().at, out)

	private fun country(x: Double, z: Double, at: DoubleArray, out: Country) {
		globe.toGlobe(x, z, at)
		val c = inland.at(x, z)
		out.inland = c
		val gx = at[0] * radius; val gy = at[1] * radius; val gz = at[2] * radius
		fun of(noise: GlobeNoise, wave: Double, octaves: Int) = (2.0 / wave).let { noise.at(gx * it, gy * it, gz * it, octaves) }
		val shore = smooth((c - COAST) / 0.3)
		val far = smooth((c - COAST) / 0.9)
		// (Ranges in long belts, not everywhere there could be one, their edges ragged.)
		val chain = 1.0 - 3.4 * abs(of(chains, 260_000.0, 2)) + 0.9 * of(tables, 150_000.0, 1)
		val range = smooth((chain + 0.75 * of(broken, 16_000.0, 3) - 0.4) / 0.6)
		// (Foothills, before one.)
		val foot = smooth((chain + 0.75 * of(broken, 16_000.0, 3) + 0.5) / 0.7)
		val hills = max(smooth((of(hilly, 9_000.0, 2) + 0.12) / 0.45), foot)
		val table = smooth((of(tables, 17_000.0, 2) - 0.12) / 0.16) * (1.0 - range)
		val top = of(tops, 2_600.0, 3)
		val near = of(rough, 620.0, 2)
		out.risen = shore
		out.foot = foot
		out.range = range; out.hills = hills; out.table = table
		out.soft = smooth((of(broken, 1_500.0, 1) + 0.5))
		out.odd = of(hilly, 3_100.0, 1)
		out.low = settings.sea + settings.relief * (3.0 * shore + 34.0 * far)
		val gentle = 9.0 + 9.0 * near + hills * (34.0 + 26.0 * top + 22.0 * near)
		// (Along the crests of a range, and highest where they come to a peak; lower between, and round its edges.)
		val crest = smooth(1.0 - 2.6 * abs(of(peaks, 6_500.0, 2)))
		val peak = smooth((of(peaks, 1_900.0, 2) + 0.05) / 0.45)
		val high = 112.0 + 78.0 * crest + (30.0 + 115.0 * crest) * peak + 26.0 * near
		val flat = 52.0 + 14.0 * top
		val over = (gentle + (flat - gentle) * table).let { it + (high - it) * range }
		out.summit = under(out.low + settings.relief * shore * max(over, 3.0), settings.sea + 1.0 + shore * (HIGHEST - settings.sea), 1.0 + BENDS * shore)
	}

	/** How much lower the layers of its rock lie at ([x], [z]) than where they're level (blocks): tilted from land to land, and folded, the more where its [range]s were thrown up. */
	fun lie(x: Double, z: Double, range: Double): Double {
		val at = room.get().at
		globe.toGlobe(x, z, at)
		fun of(noise: GlobeNoise, wave: Double, octaves: Int) = (2.0 * radius / wave).let { noise.at(at[0] * it, at[1] * it, at[2] * it, octaves) }
		val lie = settings.beds
		val everywhere = lie.fold; val ranges = lie.crumple * range
		return 420.0 * lie.tilt * of(beds, 14_000.0, 2) + (16.0 * everywhere + 44.0 * ranges) * of(folds, 900.0, 2) + (2.0 * everywhere + 5.0 * ranges) * of(folds, 130.0, 2) +
			(if (lie.broken > 0.0) 14.0 * lie.broken * of(folds, 34.0, 2) else 0.0)
	}

	/** How far down (blocks) the layers go at ([x], [z]), plain stone under them. */
	fun cover(x: Double, z: Double): Double {
		val at = room.get().at
		globe.toGlobe(x, z, at)
		return (2.0 * radius / 500.0).let { 46.0 + 24.0 * beds.at(at[0] * it, at[1] * it, at[2] * it, 2) }
	}

	/** The place at ([x], [z]); of ground looked at only every [cell] blocks, its valleys too small for that evened out. */
	fun at(x: Double, z: Double, cell: Double = 1.0): Place {
		val room = room.get()
		val country = room.country
		country(x, z, room.at, country)
		val c = country.inland
		val sea = settings.sea
		// (Kept now: what's asked of the drainage has places of its own to work out here.)
		val gx = room.at[0] * radius; val gy = room.at[1] * radius; val gz = room.at[2] * radius
		val volcano = room.volcano
		val fire = !settings.volcanoes.none && volcanoes.ask(x, z, gx, gy, gz, cell, volcano)
		if (c < COAST) {
			val shelf = smooth((COAST - c) / 0.25)
			val deep = smooth((-0.42 - c) / 0.3)
			val lumps = rough.at(gx / 90.0, gy / 90.0, gz / 90.0, 3)
			val floor = sea - 0.6 - 18.0 * shelf - 22.0 * deep + lumps * (1.0 + 5.0 * shelf + 7.0 * deep)
			if (fire && footed(volcano, floor) > floor - ROUND) return volcanic(volcano, floor, joined(floor, footed(volcano, floor)), c, 0.3, country)
			return Place(floor, NONE, NONE, c, 0.3, 0.1 + 0.3 * abs(country.odd), 0.0, 0.0, FAR)
		}
		if (!settings.worn) {
			val height = country.low + 0.6 * (country.summit - country.low)
			if (fire && (volcano.within || footed(volcano, height) > height - ROUND)) return volcanic(volcano, height, if (volcano.within) volcano.high else joined(height, footed(volcano, height)), c, erosion(country), country)
			return Place(height, NONE, NONE, c, erosion(country), 0.25 + 0.3 * country.odd, country.range, country.table, FAR)
		}
		val q = room.query
		drainage.ask(x, z, country, drainage.levels(cell), q, cell)
		var height = q.floor
		val left = max(min(country.summit, q.held) - q.floor, 0.0)
		height += left * q.evened
		if (cell < 16.0) {
			height += rough.at(gx / 22.0, gy / 22.0, gz / 22.0, 2) * min(1.0, 0.12 * q.apart) * (0.8 + 1.8 * country.range)
		}
		height = height.coerceIn(sea + min(1.0, 14.0 * (c - COAST)), HIGHEST + 6.0)
		if (fire && q.wet == Double.MAX_VALUE && q.bank <= 0.0) {
			// (Rivers by it cut down through its foot, as steep as rock stands.)
			val most = min(footed(volcano, height), height + 0.8 * max(q.shore - 8.0, 0.0))
			if (volcano.within || most > height - ROUND) return volcanic(volcano, height, if (volcano.within) most else joined(height, most), c, erosion(country), country)
		}
		var water = NONE
		if (q.wet < Double.MAX_VALUE) { height = min(height, q.bed); water = floor(q.wet) }
		else if (q.bank > 0.0) height = max(height, q.bank)
		// (Up from the valley's floor: how high up its climb a place is.)
		val up = smooth((height - q.valley) / max(12.0, 0.8 * (country.summit - q.valley)))
		val ridge = if (water != NONE) 0.0 else (0.07 + 0.6 * up) * if (country.odd < 0.0) -1.0 else 1.0
		return Place(height, water, if (water == NONE && q.bank > 0.0) floor(q.bank) else NONE, c, if (water != NONE) max(erosion(country), 0.0) else erosion(country), ridge, country.range, country.table, q.shore, water != NONE && q.lake)
	}

	/** A place on a [volcano], its ground [height] high, over what's [under] it. */
	private fun volcanic(volcano: Volcanoes.Query, under: Double, height: Double, c: Double, erosion: Double, country: Country): Place {
		val v = volcano.volcano!!
		val top = height.coerceAtMost(HIGHEST + 6.0)
		val up = smooth((top - settings.sea) / 90.0)
		// (An island's as far inland as it's high.)
		val inland = if (c < COAST) (if (top > settings.sea) COAST + 0.03 + 0.3 * smooth((top - settings.sea) / 14.0) else c) else c
		return Place(top, volcano.lake, if (volcano.lake == NONE && volcano.lava == NONE) volcano.rim else NONE, inland, erosion + (-0.45 - erosion) * smooth((up - 0.55) / 0.4), (0.07 + 0.6 * up) * if (country.odd < 0.0) -1.0 else 1.0, country.range, country.table, FAR, volcano.lake != NONE,
			Fire(volcano.lava, volcano.bare, min(under, top - 12.0), volcano.out, v.old))
	}

	/** The higher of the two, but rounded in where they meet. */
	private fun joined(a: Double, b: Double): Double { val by = max(0.0, ROUND - abs(a - b)); return max(a, b) + by * by / (4.0 * ROUND) }

	/** How high [volcano]'s ground is, going down under the [ground] round it by its foot. */
	private fun footed(volcano: Volcanoes.Query, ground: Double): Double = volcano.high + min(ground - ROUND - volcano.high, 0.0) * smooth((volcano.out - 0.7) / 0.3)

	/** The game's erosion as [country]'s biomes go by it: under −0.375 its peaks, over 0.05 its plains (as at its shores, low whatever stands inland: sand, not bare stone). */
	private fun erosion(country: Country): Double = 0.36 - 0.32 * country.hills * (1.0 - country.range) - 0.3 * country.table - 1.15 * country.range * country.risen

	/** A volcano, for looking for them: where; which ("cone", "shield", "caldera", "reef"); how high and wide, how old, whether it's active, and its lake's top. */
	class Volcano(val x: Double, val z: Double, val kind: String, val high: Double, val wide: Double, val old: Double, val active: Boolean, val lake: Double)

	/** The volcanoes about ([x], [z]): its plot's and its sea's. */
	fun volcanoes(x: Double, z: Double): List<Volcano> = volcanoes.of(x, z).map { (vx, vz, v) -> Volcano(vx, vz, v.kind.name.lowercase(), v.high, v.wide, v.old, v.active, v.lake) }

	companion object {
		/** How far inland the shore is. */
		const val COAST = -0.16

		/** No river; and how far one that isn't near is. */
		const val NONE = -1.0e9
		const val FAR = 1.0e9

		/** The highest a summit stands: under the top of the world. */
		const val HIGHEST = 292.0

		/** [height], but never over [most]: from so far under that ([bends]) it rises less and less. */
		private fun under(height: Double, most: Double, bends: Double): Double {
			val from = most - bends
			return if (height <= from) height else from + bends * (1.0 - exp((from - height) / bends))
		}

		/** How far (blocks) under the highest a summit stands it's held back so, away from the shore. */
		private const val BENDS = 40.0

		/** How far apart two grounds are that run into each other (blocks). */
		private const val ROUND = 14.0

		internal fun smooth(t: Double): Double { val c = t.coerceIn(0.0, 1.0); return c * c * (3.0 - 2.0 * c) }
	}
}
