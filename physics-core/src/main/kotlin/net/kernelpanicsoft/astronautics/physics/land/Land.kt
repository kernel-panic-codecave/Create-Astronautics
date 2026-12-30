package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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
class Land(val seed: Long, val side: Int, val settings: Settings, private val aridity: Dry = Dry { _, _ -> false }, private val cold: Cold? = null, val inland: Inland) {
	fun interface Inland { fun at(x: Double, z: Double): Double }

	/** How cold it is at a place, into [out]: its temperature as ice has it (the game's, −1 to 1; 1: none lies there), how far (blocks) within an ice sheet it is (less than 0: outside), and its temperature. */
	fun interface Cold { fun at(x: Double, z: Double, out: DoubleArray) }

	/** Whether so little rain falls at a place that a river might never leave it. */
	fun interface Dry { fun at(x: Double, z: Double): Boolean }

	internal fun dry(x: Double, z: Double): Boolean = aridity.at(x, z)

	/** Whether its rock's such as water wears caves in: where it's neither dry nor cold. */
	internal fun karst(x: Double, z: Double): Boolean {
		if (!settings.wet || dry(x, z)) return false
		val heat = DoubleArray(3)
		cold?.at(x, z, heat) ?: return true
		return heat[2] > KARST && heat[0] > 0.35
	}

	/** [relief]: how high its land stands, of Earth's; whether it's [worn] by water at all; the top of its seas. */
	data class Settings(val relief: Double = 1.0, val worn: Boolean = true, val sea: Double = 63.0, val beds: Beds = Beds(), val volcanoes: Volcanism = Volcanism(), val wet: Boolean = true)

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

	/** A place: its ground's height (solid below it), its river's top ([NONE] without one), that of the river it's the bank of ([NONE]: of none), what its biomes go by; how much of its country is mountains, and tableland (0 to 1), and how far (blocks) it is from a river, if near one; whether its river's a lake there; and how deep its dunes' [sand] is. */
	class Place(val height: Double, val water: Double, val bank: Double, val inland: Double, val erosion: Double, val ridges: Double,
		val range: Double, val table: Double, val shore: Double, val lake: Boolean = false, val fire: Fire? = null, val ice: Sheet? = null, val sand: Double = 0.0, val hole: Boolean = false, val stream: Stream? = null) {
		internal fun with(fire: Fire, height: Double = this.height, water: Double = this.water, bank: Double = this.bank): Place =
			Place(height, water, bank, inland, erosion, ridges, range, table, shore, water != NONE, fire, ice, sand)
	}

	/** A stream under a place, or by it: how far [off] its middle is, its water's top ([level]), half its width ([wide]), and how far from where it goes under the ground, or comes out ([end]). */
	class Stream(val off: Double, val level: Double, val wide: Double, val end: Double)

	/** Where a stream goes under the ground, how high its water is there, and the same of where it comes out. */
	class Sunk(val x: Double, val z: Double, val level: Double, val outX: Double, val outZ: Double, val outLevel: Double)

	/** What a hot spring makes of one: whether it's [sour] (sulphur in it, and in the air over it); whether it's a crater's [lake]; and how far out in its pool it is (1: its edge; [FAR]: just of its field), or, by a lake, how high over it (blocks). */
	class Spring(val sour: Boolean, val lake: Boolean, val at: Double)

	/** What a volcano makes of a place: [lava] in it up to there ([NONE]: none), how [bare] it is of soil (0 to 1), down to where ([from]) its rock is its own, how far out it is (0 its middle, 1 its foot) and how [old] (0 to 1); how far [aside] of a lava tube's middle it is, and how [deep] that is (blocks). */
	class Fire(val lava: Double, val bare: Double, val from: Double, val out: Double, val old: Double, val aside: Double = FAR, val deep: Double = 0.0, val spring: Spring? = null) {
		internal fun with(spring: Spring): Fire = Fire(lava, bare, from, out, old, FAR, 0.0, spring)
	}

	val globe = GuyouMap(side / 2.0)
	private val radius = side / (2.0 * PI)
	private val chains = GlobeNoise(seed xor 0x51AB1E)
	private val broken = GlobeNoise(seed xor 0x51AB1F)
	private val hilly = GlobeNoise(seed xor 0x51AB20)
	private val tables = GlobeNoise(seed xor 0x51AB21)
	private val tops = GlobeNoise(seed xor 0x51AB22)
	private val rough = GlobeNoise(seed xor 0x51AB23)
	private val canyons = GlobeNoise(seed xor 0xCA2B0)
	private val beds = GlobeNoise(seed xor 0x51AB24)
	private val peaks = GlobeNoise(seed xor 0x51AB26)
	private val folds = GlobeNoise(seed xor 0x51AB25)

	internal val drainage = Drainage(this)

	private val volcanoes = Volcanoes(this)
	private val ice = Ice(this)
	private val dunes = Dunes(this)
	private val springs = Springs(this)
	private val caverns = Caverns(this)

	private class Room { val at = DoubleArray(3); val country = Country(); val query = Drainage.Query(); val cave = Caverns.Query(); val heat = DoubleArray(3); val sand = Dunes.Query(); val volcano = Volcanoes.Query(); val ice = Ice.Query(); val chill = DoubleArray(3) }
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

	/** Ice over a place's ground: from [from] (its ground, or, afloat, some way down in the sea) up to the place's height; whether it's a glacier's edge, under what that's brought down ([rubble]); how high the ground under it is. */
	class Sheet(val from: Double, val ground: Double, val rubble: Boolean)

	/** The place at ([x], [z]), what ice there is on it and all; of ground looked at only every [cell] blocks, its valleys too small for that evened out. */
	fun at(x: Double, z: Double, cell: Double = 1.0): Place {
		val room = room.get()
		val chill = room.chill
		val q = room.query
		q.lowest = Double.MAX_VALUE; q.glaciers = 0
		if (cold == null) return sprung(x, z, cell)
		cold.at(x, z, chill)
		if (chill[0] < 0.35) q.lowest = Ice.lowest(chill[0])
		val warm = chill[0]; val within = chill[1]; val hot = chill[2]
		val place = sprung(x, z, cell)
		if (warm >= 0.35 && within < -Ice.SHED) {
			if (hot < 0.5 || place.water != NONE || place.bank != NONE || place.fire != null || place.hole || !settings.worn) return place
			globe.toGlobe(x, z, room.at)
			val country = room.country; val sand = room.sand
			if (!dunes.ask(room.at[0] * radius, room.at[1] * radius, room.at[2] * radius, country, hot, place.shore, cell, sand)) return place
			val flat = country.low + 0.3 * (country.summit - country.low)
			return Place(min(place.height + (flat - place.height) * smooth(1.2 * sand.much) + sand.deep, HIGHEST + 6.0), NONE, NONE, place.inland, place.erosion, place.ridges, place.range, place.table, place.shore, sand = sand.deep)
		}
		if (place.hole) return place
		// (None on what's lately run from a volcano.)
		if (place.fire != null && (place.fire.bare > 0.4 || place.fire.lava != NONE || place.fire.spring != null)) return place
		val ice = room.ice
		globe.toGlobe(x, z, room.at)
		this.ice.ask(x, z, room.at[0] * radius, room.at[1] * radius, room.at[2] * radius, room.country, place.height, place.water, q, within, cell, ice)
		if (ice.top == NONE) return place
		return Place(min(ice.top, HIGHEST + 8.0), NONE, NONE, place.inland, place.erosion, place.ridges, place.range, place.table, place.shore, false, place.fire, Sheet(ice.from, place.height, ice.rubble))
	}

	/** The place at ([x], [z]) under any ice; of ground looked at only every [cell] blocks, its valleys too small for that evened out. */
	/** [place], or what's down the hole where a cavern's roof has fallen in there: sheer, what fell heaped in the middle; water, if it's low enough. */
	private fun holed(x: Double, z: Double, place: Place, cell: Double): Place {
		if (place.stream != null) return place
		val room = room.get(); val out = room.cave
		globe.toGlobe(x, z, room.at)
		val any = caverns.ask(x, z, room.at[0] * radius, room.at[1] * radius, room.at[2] * radius, out) { room.query.glaciers = 0; ground(x, z, cell) }
		if (!any || out.hole <= 0.0) return place
		// (Its lip first, the chamber still under that; then sheer.)
		if (out.hole < LIP) return Place(place.height - 1.6 * out.hole, NONE, NONE, place.inland, place.erosion, place.ridges, place.range, place.table, place.shore)
		val low = min(out.floor + 0.5 * min(out.hole - LIP, 9.0), place.height - 1.6 * LIP)
		val water = if (out.level != NONE && low < out.level - 1.0) out.level else NONE
		return Place(low, water, NONE, place.inland, place.erosion, place.ridges, place.range, place.table, place.shore, water != NONE, hole = true)
	}

	/** A cavern under a place: its [floor] and [roof], and its water's top ([NONE]: none). */
	class Cave(val floor: Double, val roof: Double, val level: Double, val stream: Boolean = false)

	/**
	 * The cavern (or lava tube) under ([x], [z]), if there is, its [ground] so high there: sealed off from the sea, and from rivers' water ([wet]: there's some over it, or
	 * by it); [fallen] in there, or not; on a volcano, by its [fire]; or the one its [stream] runs in.
	 */
	fun cave(x: Double, z: Double, ground: Double, wet: Boolean, fallen: Boolean, fire: Fire?, stream: Stream? = null): Cave? {
		if (!settings.worn) return null
		if (stream != null) return tunnel(x, z, stream)
		if (fire != null) {
			if (fire.aside >= TUBE || wet || ground < settings.sea + 2.0) return null
			val tall = TUBE * sqrt(1.0 - (fire.aside / TUBE) * (fire.aside / TUBE))
			return Cave(ground - fire.deep - 0.55 * tall, ground - fire.deep + 0.75 * tall, NONE)
		}
		val room = room.get(); val out = room.cave
		globe.toGlobe(x, z, room.at)
		if (!caverns.ask(x, z, room.at[0] * radius, room.at[1] * radius, room.at[2] * radius, out) {}) return null
		if (fallen) return Cave(ground, Double.MAX_VALUE, out.level)
		val sealed = if (wet || ground < settings.sea + 3.0) SEALED else COVERED
		val roof = min(out.roof, ground - sealed)
		return if (roof > out.floor + 2.0) Cave(out.floor, roof, out.level) else null
	}

	/** The cave a [stream] runs in: a bank either side, wide enough to walk; its mouths taller, and wider in places. Null: past its walls. */
	private fun tunnel(x: Double, z: Double, stream: Stream): Cave? {
		val at = room.get().at
		globe.toGlobe(x, z, at)
		fun of(wave: Double, octaves: Int, more: Double) = (radius / wave).let { rough.at(at[0] * it + more, at[1] * it, at[2] * it, octaves) }
		val broad = of(38.0, 2, 5.0); val lumps = of(9.0, 2, 0.0)
		val mouth = 1.0 - smooth(stream.end / 16.0)
		val wide = stream.wide + 3.0 + 5.0 * max(broad, 0.0) * (1.0 - mouth) + 1.5 * mouth + 1.2 * lumps
		if (stream.off >= wide) return null
		val e = stream.off / wide
		val roof = stream.level + (6.5 + 6.0 * max(broad, 0.0) + 2.5 * mouth) * sqrt(1.0 - e * e) + 1.4 * lumps + 0.8
		val level = floor(stream.level)
		val bed = stream.off / stream.wide
		val low = if (bed < 1.0) level - 1.0 - (1.4 + 0.22 * stream.wide) * sqrt(1.0 - bed * bed) else level + 1.35 + 1.6 * smooth((stream.off - stream.wide - 1.0) / (wide - stream.wide)) * (1.0 + lumps)
		return if (roof > low + 1.5) Cave(low, roof, level, true) else null
	}

	/** How high the ground is over a [stream], its valley filled across: sheer where it goes in and comes out, down to either side. */
	private fun filled(stream: Stream, gx: Double, gy: Double, gz: Double): Double {
		val lumps = rough.at(gx / 24.0, gy / 24.0, gz / 24.0, 3)
		val back = smooth((stream.end + 4.0 * rough.at(gx / 11.0, gy / 11.0, gz / 11.0, 2) - 1.0) / 5.0)
		return stream.level + (20.0 + 5.0 * lumps) * back - 0.006 * stream.off * stream.off - 30.0 * (1.0 - back)
	}

	/** The ground, with what hot springs there are. */
	private fun sprung(x: Double, z: Double, cell: Double): Place {
		val place = ground(x, z, cell)
		if (place.fire == null && cell <= HOLES && settings.worn && place.water == NONE && place.bank == NONE && place.height > settings.sea + 3.0) return holed(x, z, place, cell)
		if (place.fire == null || !settings.volcanoes.lakes || cell > SPRINGS) return place
		return springs.at(x, z, place, room.get().volcano) { room.get().query.glaciers = 0; ground(x, z, cell) }
	}

	internal fun ground(x: Double, z: Double, cell: Double): Place {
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
		// (Canyon country: a plateau, its rivers deep in it. None by the sea, in ranges, or where it's cold.)
		var much = if (country.inland < COAST + 0.15) 0.0 else smooth((canyons.at(gx / 22_000.0, gy / 22_000.0, gz / 22_000.0, 2) - 0.13) / 0.12) * (1.0 - smooth(country.range / 0.4)) * smooth((c - COAST - 0.15) / 0.2)
		if (much > 0.0 && cold != null) { cold.at(x, z, room.heat); much *= smooth((room.heat[2] - 0.1) / 0.2) }
		q.plateau = 0.0
		if (much > 0.0) {
			q.plateau = min(country.low + settings.relief * (88.0 + 30.0 * rough.at(gx / 1500.0, gy / 1500.0, gz / 1500.0, 3)), HIGHEST - 20.0)
			// (Wider and narrower along it; bays and noses in its sides.)
			q.jag = 26.0 * rough.at(gx / 75.0, gy / 75.0, gz / 75.0, 3) + 62.0 * rough.at(gx / 420.0, gy / 420.0, gz / 420.0, 2)
			q.ledges = 14.0 * rough.at(gx / 700.0, gy / 700.0, gz / 700.0, 1)
		}
		q.unders = true
		drainage.ask(x, z, country, drainage.levels(cell), q, cell)
		val plateau = q.plateau; q.plateau = 0.0
		var height = q.floor
		val left = max(min(country.summit, q.held) - q.floor, 0.0)
		height += left * q.evened
		if (cell < 16.0) {
			height += rough.at(gx / 22.0, gy / 22.0, gz / 22.0, 2) * min(1.0, 0.12 * q.apart) * (0.8 + 1.8 * country.range)
		}
		if (much > 0.0) {
			// (On top, still a little of the country's own ups and downs.)
			val most = min(q.canyon, plateau) + 0.3 * (height - country.low).coerceIn(0.0, 40.0) * smooth((min(q.canyon, plateau) - plateau + 6.0) / 6.0) * smooth((q.shore - 90.0) / 200.0)
			height += (most - height) * much
		}
		height = height.coerceIn(sea + min(1.0, 14.0 * (c - COAST)), HIGHEST + 6.0)
		if (fire && q.wet == Double.MAX_VALUE && q.bank <= 0.0) {
			// (Rivers by it cut down through its foot, as steep as rock stands.)
			val most = min(footed(volcano, height), height + 0.8 * max(min(q.shore, q.under) - 8.0, 0.0))
			if (volcano.within || most > height - ROUND) return volcanic(volcano, height, if (volcano.within) most else joined(height, most), c, erosion(country), country)
		}
		val stream = if (q.under < STREAM) Stream(q.under, q.underLevel, q.underWide, q.underEnd) else null
		if (stream != null) height = min(joined(height, max(filled(stream, gx, gy, gz), height - ROUND)), HIGHEST + 6.0)
		var water = NONE
		if (q.wet < Double.MAX_VALUE) { height = min(height, q.bed); water = floor(q.wet) }
		else if (q.bank > 0.0) height = max(height, q.bank)
		// (Up from the valley's floor: how high up its climb a place is.)
		val up = smooth((height - q.valley) / max(12.0, 0.8 * (country.summit - q.valley)))
		val ridge = if (water != NONE) 0.0 else (0.07 + 0.6 * up) * if (country.odd < 0.0) -1.0 else 1.0
		return Place(height, water, if (water == NONE && q.bank > 0.0) floor(q.bank) else NONE, c, if (water != NONE) max(erosion(country), 0.0) else erosion(country), ridge, country.range, country.table, q.shore, water != NONE && q.lake, stream = stream)
	}

	/** A place on a [volcano], its ground [height] high, over what's [under] it. */
	private fun volcanic(volcano: Volcanoes.Query, under: Double, height: Double, c: Double, erosion: Double, country: Country): Place {
		val v = volcano.volcano!!
		val top = height.coerceAtMost(HIGHEST + 6.0)
		val up = smooth((top - settings.sea) / 90.0)
		// (An island's as far inland as it's high.)
		val inland = if (c < COAST) (if (top > settings.sea) COAST + 0.03 + 0.3 * smooth((top - settings.sea) / 14.0) else c) else c
		return Place(top, volcano.lake, if (volcano.lake == NONE && volcano.lava == NONE) volcano.rim else NONE, inland, erosion + (-0.45 - erosion) * smooth((up - 0.55) / 0.4), (0.07 + 0.6 * up) * if (country.odd < 0.0) -1.0 else 1.0, country.range, country.table, FAR, volcano.lake != NONE,
			Fire(volcano.lava, volcano.bare, min(under, top - 12.0), volcano.out, v.old, volcano.aside, volcano.deep))
	}

	/** The higher of the two, but rounded in where they meet. */
	private fun joined(a: Double, b: Double): Double { val by = max(0.0, ROUND - abs(a - b)); return max(a, b) + by * by / (4.0 * ROUND) }

	/** How high [volcano]'s ground is, going down under the [ground] round it by its foot. */
	private fun footed(volcano: Volcanoes.Query, ground: Double): Double = volcano.high + min(ground - ROUND - volcano.high, 0.0) * smooth((volcano.out - 0.7) / 0.3)

	/** The game's erosion as [country]'s biomes go by it: under −0.375 its peaks, over 0.05 its plains (as at its shores, low whatever stands inland: sand, not bare stone). */
	private fun erosion(country: Country): Double = 0.36 - 0.32 * country.hills * (1.0 - country.range) - 0.3 * country.table - 1.15 * country.range * country.risen

	/** A volcano, for looking for them: where; which ("cone", "shield", "caldera", "reef"); how high and wide, how old, whether it's active, its lake's top, and whether that's sour. */
	class Volcano(val x: Double, val z: Double, val kind: String, val high: Double, val wide: Double, val old: Double, val active: Boolean, val lake: Double, val sour: Boolean)

	/** A hot spring's pool, for looking for them: where, its water's top, about how [wide] (its radius), whether it's [sour]. */
	class Pool(val x: Double, val z: Double, val level: Double, val wide: Double, val sour: Boolean)

	/** The volcanoes about ([x], [z]): its plot's and its sea's. */
	fun volcanoes(x: Double, z: Double): List<Volcano> = volcanoes.of(x, z).map { (vx, vz, v) -> Volcano(vx, vz, v.kind.name.lowercase(), v.high, v.wide, v.old, v.active, v.lake, v.sour) }

	/** The streams by ([x], [z]) that go under the ground. */
	fun sunk(x: Double, z: Double): List<Sunk> = drainage.unders(x, z)

	/** The biggest pool of each field of hot springs of [volcanoes]' about ([x], [z]). */
	fun springs(x: Double, z: Double): List<Pool> = if (!settings.volcanoes.lakes) emptyList() else volcanoes.of(x, z).flatMap { springs.list(it.volcano, it.x, it.z, it.turn) }

	companion object {
		/** How much ground there is over a cavern, at least; and under water. */
		private const val COVERED = 9.0
		/** How wide a lava tube is (from its middle, blocks). */
		private const val TUBE = 6.5
		private const val SEALED = 22.0
		/** How far from a stream under the ground it's still told of (blocks); and how warm it is, at least, where there's one (the game's temperature). */
		private const val STREAM = 40.0
		private const val KARST = -0.15

		/** Ground seen every so many blocks has no springs to be seen. */
		private const val SPRINGS = 24.0
		private const val HOLES = 8.0
		/** How wide the lip of a hole down to a cavern is (blocks). */
		private const val LIP = 2.5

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
