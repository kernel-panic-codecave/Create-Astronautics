package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/** How a star ends: a heavy one's core falling in; a white dwarf that's taken too much from its companion; a lighter one shedding its outside, quietly. */
enum class DeathSort { COLLAPSE, BURST, SHED }

/**
 * The end of star [star], born [mass] suns, at [years] on the galactic clock, at [place] (light years); [seed] its cloud's,
 * [scale] how big that grows beside a real one: in a galaxy smaller than the Milky Way they'd fill its arms.
 */
class Death(val star: Long, val sort: DeathSort, val years: Double, val mass: Double, val place: DoubleArray, val seed: Long, private val scale: Double = 1.0) {
	/** How far out what it's thrown off is [since] years after (light years). */
	fun reach(since: Double): Double = when {
		since <= 0.0 -> 0.0
		// (A tenth of a millionth of light's speed and more, a sun's thrown off in some thousands of years: a light year or two.)
		sort === DeathSort.SHED -> 0.05 + 1.0e-4 * since
		// (While it's among its planets slowed some 60 times, so there's time to see it.)
		since < SLOW -> FRONT * since
		since < FREE -> { val f = (since - SLOW) / (FREE - SLOW); FRONT * since * (1.0 - f) + scale * FAST * since * f }
		// (At a fiftieth of light's speed, till it's swept up as much as it is: then ever slower.)
		since < SWEPT -> scale * FAST * since
		else -> scale * FAST * SWEPT * (since / SWEPT).pow(0.4)
	}

	/** How long after (years) what it's thrown off comes [out] light years out. */
	fun arrives(out: Double): Double {
		var low = 0.0
		var high = 1.0
		while (reach(high) < out && high < Deaths.LASTS) high *= 2.0
		repeat(50) { val middle = 0.5 * (low + high); if (reach(middle) < out) low = middle else high = middle }
		return high
	}

	/** How old its cloud looks, 0 when it's thrown off to 1 when it's gone. */
	fun faded(since: Double): Double = (since / (if (sort === DeathSort.SHED) Deaths.SHED_LASTS else Deaths.LASTS)).coerceIn(0.0, 1.0)

	/** How bright (suns) it is itself [since] years after: up in days; a collapse's holds some hundred days and drops, a burst's is brighter and falls at once; then both fade over a year or two by what's radioactive in them. None for one that's only shed. */
	fun glare(since: Double): Double {
		if (since <= 0.0 || sort === DeathSort.SHED) return 0.0
		val rise = 1.0 - exp(-since / RISES)
		val fades = 0.1 * exp(-since / LINGERS)
		return if (sort === DeathSort.BURST) 5.0e9 * rise * (0.9 * exp(-since / FALLS) + fades)
		else 5.0e8 * rise * (0.9 / (1.0 + exp((since - HOLDS) / DROPS)) + fades)
	}

	/** [was], the star there'd have been in its place, as this one is at [t] on the clock: doomed, or what's left. */
	fun star(was: Star, t: Double): Star {
		val since = t - years
		val life = Stellar.lifetime(mass)
		if (sort === DeathSort.BURST) {
			// (Its companion's lighter, so slower: swollen now, and giving. Flung off by the blast, it's all there is.)
			val young = COMPANION * mass
			val age = 0.97 * Stellar.lifetime(young)
			val other = Stellar.evolve(young, age)
			if (since >= 0.0) return was.of(young, age, other)
			val heavy = Stellar.evolve(mass, maxOf(age, life * 1.01)).let { Stellar.Evolved(it.kind, 1.38, it.luminosity, it.radius, it.temperature) }
			val a = 3.0 * other.radius * StarHistory.SOLAR_RADIUS
			return was.of(mass, age, heavy, listOf(CompanionStar(1, young, other.kind, other.mass, other.luminosity, other.radius, other.temperature,
				KeplerOrbit(a, 0.0, 0.0, 0.0, 0.0, 0.0, heavy.mass, other.mass))))
		}
		// (At the very end of its life, whenever that is within some thousands of years.)
		val age = if (since < 0.0) life * (1.0 - 1.0e-6) else life + since
		val now = Stellar.evolve(mass, age)
		return was.of(mass, age, if (sort === DeathSort.SHED && since >= 0.0) bare(now, since) else now)
	}

	/** A white dwarf just laid bare: far hotter at first. */
	private fun bare(now: Stellar.Evolved, since: Double): Stellar.Evolved {
		val t = now.temperature + 85_000.0 / (1.0 + since / 6000.0)
		return Stellar.Evolved(now.kind, now.mass, Stellar.light(now.radius, t), now.radius, t)
	}

	private fun Star.of(initial: Double, age: Double, now: Stellar.Evolved, companions: List<CompanionStar> = emptyList()) =
		Star(id, guidingRadius, guidingAngle, height, epicycle, epicyclePhase, initial, age, now.kind, now.mass, now.luminosity, now.radius, now.temperature, companions)

	companion object {
		/** How fast (light years a year) it goes out among its planets: 34 seconds of play an AU, as a year is 20 minutes. */
		const val FRONT = 1200.0 / 34.0 * Wreck.AU

		/** How long (years) it goes so slowly, and from when on as fast as it truly would. */
		const val SLOW = 4.0
		private const val FREE = 30.0
		private const val FAST = 0.02
		private const val SWEPT = 200.0
		private const val RISES = 0.015
		private const val HOLDS = 0.3
		private const val DROPS = 0.02
		private const val FALLS = 0.08
		private const val LINGERS = 0.4
		private const val COMPANION = 0.4
	}
}

/**
 * [galaxy]'s calendar of stars' deaths (docs/space.md, Stars' lives): the clock cut into slots of [GalaxyParameters.deathsEvery] years (or the real odds'
 * if that's oftener), back and ahead, each with one, its place drawn from where stars are born. Its star's one the galaxy has anyway, only its
 * kind changed: nothing's searched for, and names and places stay as they are.
 */
class Deaths(private val galaxy: Galaxy) {
	/** All there are, by their time. */
	val all: List<Death>
	private val byStar: Map<Long, Death>
	private val byCell: Map<Long, List<Death>>

	/** How far apart (light years) supernovae are kept; how big their clouds are beside real ones. */
	private val apart = APART * galaxy.radius
	private val scale = sqrt(galaxy.radius / GalaxyPresets.MILKY_WAY_RADIUS_LY).coerceAtMost(1.0)

	init {
		val every = galaxy.parameters.deathsEvery
		val taken = HashMap<Long, Death>()
		if (every > 0.0) {
			val slot = minOf(every, REAL / galaxy.parameters.stars)
			val slots = (LASTS / slot).toInt()
			for (k in -slots until slots) {
				val random = SeededRandom(Hash.of(galaxy.seed, 0xDEADL, k.toLong()))
				val sort = if (random.chance(BURSTS)) DeathSort.BURST else DeathSort.COLLAPSE
				add(taken, sort, (k + random.nextDouble()) * slot, random)
			}
			val quiet = minOf(every * SHEDS, SHED_REAL / galaxy.parameters.stars)
			for (k in -(SHED_LASTS / quiet).toInt() until 0) {
				val random = SeededRandom(Hash.of(galaxy.seed, 0x5EDL, k.toLong()))
				add(taken, DeathSort.SHED, (k + random.nextDouble()) * quiet, random)
			}
		}
		byStar = taken
		all = taken.values.sortedBy { it.years }
		byCell = all.groupBy { StarId.cell(it.star) }
	}

	private fun add(taken: MutableMap<Long, Death>, sort: DeathSort, years: Double, random: SeededRandom) {
		val out = DoubleArray(4)
		val home = galaxy.position(galaxy.home, 0.0)
		repeat(TRIES) { tries ->
			galaxy.shape.sample(random, out)
			// (Those that live fast die where they're born. Where nothing is being born, wherever they are.)
			if (sort === DeathSort.COLLAPSE && tries < TRIES / 2 && random.nextDouble() > sqrt(galaxy.shape.births(out[0], out[1], out[2]))) return@repeat
			val place = DoubleArray(3) { out[it] * galaxy.radius }
			val away = sqrt((0..2).sumOf { (place[it] - home[it]).pow(2) })
			if (away < (if (sort === DeathSort.SHED) QUIET_AWAY else AWAY)) return@repeat
			// (Each its own: no heap of them where most are born.)
			if (sort !== DeathSort.SHED && tries < TRIES * 3 / 4 && taken.values.any { it.sort !== DeathSort.SHED && (0..2).sumOf { k -> (place[k] - it.place[k]).pow(2) } < apart * apart }) return@repeat
			val (x, y, z) = IntArray(3) { floor(place[it] / galaxy.cellSize).toInt() }.toList()
			if (listOf(x, y, z).any { it !in -32768..32767 }) return@repeat
			val count = galaxy.cellCount(x, y, z)
			if (count == 0) return@repeat
			val star = StarId.of(x, y, z, random.nextInt(count))
			if (star in taken) return@repeat
			val mass = when (sort) {
				// (Fewer the heavier: Salpeter's law, 8 to 60 suns.)
				DeathSort.COLLAPSE -> (HEAVY + random.nextDouble() * (60.0.pow(-1.35) - HEAVY)).pow(-1.0 / 1.35)
				DeathSort.BURST -> random.range(3.0, 7.0)
				DeathSort.SHED -> random.range(1.0, 4.0)
			}
			taken[star] = Death(star, sort, years, mass, galaxy.placeIn(star), random.nextLong(), scale)
			return
		}
	}

	/** Those from [from] (not itself) to [to] on the clock. */
	fun between(from: Double, to: Double): List<Death> = all.filter { it.years > from && it.years <= to }

	/** Star [id]'s, or null if it's none of these. */
	fun of(id: Long): Death? = byStar[id]

	/** Those of the cell [key]'s stars. */
	internal fun inCell(key: Long): List<Death> = byCell[key].orEmpty()

	companion object {
		/** How long (years) a supernova's cloud is there to be seen, and one shed; as far ahead are those to come known. */
		const val LASTS = 30_000.0
		const val SHED_LASTS = 20_000.0

		/** How often in truth, times how many stars there are: from this galaxy's own stars' masses and ages. */
		private const val REAL = 1.9e12
		private const val SHED_REAL = 1.0e11

		/** How many times rarer than supernovae shedding is made; how many of the supernovae are white dwarfs'. */
		private const val SHEDS = 1.5
		private const val BURSTS = 0.25

		/** How far (light years) from Earth they're kept. */
		const val AWAY = 50.0
		private const val QUIET_AWAY = 8.0

		private const val TRIES = 400
		private const val APART = 0.03
		private val HEAVY = Stellar.SUPERNOVA_MASS.pow(-1.35)
	}
}
