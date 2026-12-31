package net.kernelpanicsoft.astronautics.physics.galaxy

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What a galaxy is made from: its [seed], its kind ([preset]), how many [stars] it has (at most the Milky Way's), its
 * [radius] in light years (by default the Milky Way's scaled to keep its stars' spacing), how long a turn round it
 * takes at half its radius ([rotationPeriod], years), and how far its stars wander off circular orbits ([epicycle], a
 * fraction of the radius: 0 by default, since every lookup searches that far round a place: the Milky Way's real 0.4%
 * would be 600 light years of cells).
 */
class GalaxyParameters(
	val seed: Long,
	val preset: GalaxyPreset = GalaxyPresets.MILKY_WAY,
	stars: Double = 1e4,
	radius: Double? = null,
	val rotationPeriod: Double = 2.3e8,
	val epicycle: Double = 0.0,
	/** How often (years) a star explodes somewhere in it, if not oftener by the real odds; 0: none do ([Deaths]). */
	val deathsEvery: Double = DEATHS_EVERY,
) {
	val stars: Double = stars.coerceIn(1.0, GalaxyPresets.MILKY_WAY_STARS)
	val radius: Double = radius ?: (GalaxyPresets.MILKY_WAY_RADIUS_LY * (this.stars / GalaxyPresets.MILKY_WAY_STARS).pow(1.0 / 3.0))

	companion object {
		/** 40 hours of play, at 20 minutes a year. */
		const val DEATHS_EVERY = 120.0
	}
}

/**
 * A galaxy, generated on demand: its stars from its density, cell by cell, each cell's from a hash of the seed and
 * its place (so the same everywhere, in any order, on any thread), and their motion on rails from one galactic clock.
 *
 * Coordinates: light years from the centre, the disk in the x-z plane, y its axis. Time: years. Stars turn round the
 * centre at their guiding radius' angular rate (a rotation curve flat outside its core) with a small epicycle; their
 * heights stay as generated (no vertical oscillation yet).
 *
 * Its bodies are of [classes].
 *
 * Thread-safe: generation is pure, the cell cache concurrent.
 */
class Galaxy(val parameters: GalaxyParameters, val classes: PlanetClasses = PlanetClasses.OWN) {
	val seed = parameters.seed
	val radius = parameters.radius
	val shape: GalaxyShape = parameters.preset.shape(seed)

	/** Its central black hole (at its centre, id [StarId.CORE]). */
	val core: CentralBlackHole = CentralBlackHole.of(parameters.radius, parameters.preset.design.bulgeShare)

	/** It as a star ([star] by [StarId.CORE]; none of the stars [near] anywhere): still at the centre, with a system of its own, empty. */
	val coreStar: Star by lazy {
		Star(StarId.CORE, 0.0, 0.0, 0.0, 0.0, 0.0, core.mass, Stellar.GALAXY_AGE, StellarKind.BLACK_HOLE, core.mass, 0.0, Stellar.HORIZON_PER_SUN * core.mass, 0.0)
	}

	/** Its space cut into cells (round stars, and interstellar ones between sparse stars): each a dimension. */
	val spaceCells: SpaceCells by lazy { SpaceCells(this) }

	/** Stars per cubic light year at the densest place (an upper bound). */
	private val peakDensity = parameters.stars * shape.peak / (radius * radius * radius)

	/**
	 * The cells' side, light years: about [PER_CELL] stars at the densest place, at least the radius over 30000 (so
	 * cell coordinates fit their 16 bits) and at most a twentieth of the radius (so the density is sampled finely).
	 */
	val cellSize: Double = ((PER_CELL / peakDensity).pow(1.0 / 3.0)).coerceIn(radius / 30_000.0, radius / 20.0)

	/** Rotation: speed at half the radius from the period; flat outside the core ([CORE] of the radius). */
	private val speed: Double = run {
		val half = 0.5 * radius
		2.0 * PI * half / parameters.rotationPeriod * sqrt(half * half + (CORE * radius).pow(2)) / half
	}

	/** Orbital speed (light years a year) at [rho] from the axis. */
	fun circularSpeed(rho: Double): Double = speed * rho / sqrt(rho * rho + (CORE * radius).pow(2))

	/** Angular rate (radians a year) at [rho]. */
	fun angularRate(rho: Double): Double = circularSpeed(maxOf(rho, 1e-9)) / maxOf(rho, 1e-9)

	/** Stars per cubic light year at (x, y, z). */
	fun density(x: Double, y: Double, z: Double): Double = parameters.stars * shape.density(x / radius, y / radius, z / radius) / (radius * radius * radius)

	/** Its stars' deaths, past and to come. */
	val deaths: Deaths by lazy { Deaths(this) }

	/** Its clock, as far as it's been told ([advance]): which of [deaths] have been. */
	@Volatile
	var years = 0.0
		private set

	/** The clock on to [t] years: those that have died since are as they are now. They're returned. */
	@Synchronized
	fun advance(t: Double): List<Death> {
		val before = years
		if (t <= before) return emptyList()
		years = t
		val died = deaths.between(before, t)
		for (death in died) {
			cells.remove(StarId.cell(death.star))
			systems.remove(death.star)
		}
		for ((star, wreck) in wrecks) if (wreck.stage(before) != wreck.stage(t)) systems.remove(star)
		return died
	}

	/** The stars that have died since the world began, and when that was (play time, seconds): their planets went straight on from then. */
	val loosed: Map<Long, Double> get() = letGo
	private val letGo = ConcurrentHashMap<Long, Double>()
	private val wrecks = ConcurrentHashMap<Long, Wreck>()

	/** Star [id]'s planets are held no more, from play time [at] (seconds). */
	fun loose(id: Long, at: Double) {
		letGo[id] = at
		wrecks.remove(id)
		systems.remove(id)
	}

	/** What star [id]'s death makes of its system, if it's died since the world began. */
	fun wreck(id: Long): Wreck? {
		val at = letGo[id] ?: return null
		val death = deaths.of(id) ?: return null
		return wrecks.computeIfAbsent(id) {
			val star = born(StarId.cellX(id), StarId.cellY(id), StarId.cellZ(id))[StarId.index(id)]
			Wreck(death, StarSystem.generate(this, death.star(star, death.years - 1.0)), at)
		}
	}

	private val cells = ConcurrentHashMap<Long, List<Star>>()

	/** The stars of cell ([sx], [sy], [sz]) (cached). */
	fun cell(sx: Int, sy: Int, sz: Int): List<Star> {
		val key = StarId.of(sx, sy, sz, 0)
		cells[key]?.let { return it }
		if (cells.size > CELL_CACHE) cells.clear()
		val made = generate(sx, sy, sz)
		cells[key] = made
		return made
	}

	/**
	 * Cell ([sx], [sy], [sz])'s expected star count and the most density in it: the density sampled at its eight
	 * octants' middles (a cell is small against the density's scales).
	 */
	private fun cellDensity(sx: Int, sy: Int, sz: Int): DoubleArray {
		val s = cellSize
		var sum = 0.0
		var most = 0.0
		for (i in 0 until 2) for (j in 0 until 2) for (k in 0 until 2) {
			val d = density((sx + (i + 0.5) / 2) * s, (sy + (j + 0.5) / 2) * s, (sz + (k + 0.5) / 2) * s)
			sum += d
			most = maxOf(most, d)
		}
		return doubleArrayOf(sum / 8.0 * s * s * s, most)
	}

	/** Cell ([sx], [sy], [sz])'s star count, without making its stars: the generator's own first draw. */
	fun cellCount(sx: Int, sy: Int, sz: Int): Int =
		minOf(SeededRandom(Hash.of(seed, sx.toLong(), sy.toLong(), sz.toLong())).poisson(cellDensity(sx, sy, sz)[0]), Designation.MOST_INDEX)

	private fun generate(sx: Int, sy: Int, sz: Int): List<Star> {
		val stars = born(sx, sy, sz)
		val deaths = deaths.inCell(StarId.of(sx, sy, sz, 0))
		if (deaths.isEmpty()) return stars
		return stars.map { star -> deaths.firstOrNull { it.star == star.id }?.star(star, years) ?: star }
	}

	/** Where star [id] is, whatever's become of it (light years). */
	internal fun placeIn(id: Long): DoubleArray = position(born(StarId.cellX(id), StarId.cellY(id), StarId.cellZ(id))[StarId.index(id)], 0.0)

	/** The cell's stars as if none were to die ([deaths]). */
	private fun born(sx: Int, sy: Int, sz: Int): List<Star> {
		val random = SeededRandom(Hash.of(seed, sx.toLong(), sy.toLong(), sz.toLong()))
		val s = cellSize
		val x0 = sx * s
		val y0 = sy * s
		val z0 = sz * s
		val (expected, most) = cellDensity(sx, sy, sz).let { it[0] to it[1] }
		// (At most 255: a designation holds a cell's index in 8 bits. About 32 is the most expected anywhere. The first
		// draw: cellCount repeats it.)
		val count = minOf(random.poisson(expected), Designation.MOST_INDEX)
		if (count == 0) return emptyList()
		val envelope = 1.5 * most
		val stars = ArrayList<Star>(count)
		for (n in 0 until count) {
			// (Its place: rejection against the density, a few hundred tries; else wherever the last try fell.)
			var x = 0.0
			var y = 0.0
			var z = 0.0
			for (tries in 0 until 256) {
				x = x0 + s * random.nextDouble()
				y = y0 + s * random.nextDouble()
				z = z0 + s * random.nextDouble()
				if (random.nextDouble() * envelope <= density(x, y, z)) break
			}
			stars += star(StarId.of(sx, sy, sz, n), x, y, z, SeededRandom(random.nextLong()))
		}
		return stars
	}

	private fun star(id: Long, x: Double, y: Double, z: Double, random: SeededRandom): Star {
		val initial = Stellar.initialMass(random)
		val age = Stellar.age(shape.youth(x / radius, y / radius, z / radius), shape.births(x / radius, y / radius, z / radius), random)
		val now = Stellar.evolve(initial, age)
		val wander = parameters.epicycle * radius * minOf(abs(random.gaussian()), 3.0)
		val phase = 2.0 * PI * random.nextDouble()
		return Star(id, sqrt(x * x + z * z), atan2(z, x), y, wander, phase,
			initial, age, now.kind, now.mass, now.luminosity, now.radius, now.temperature, companions(initial, age, now.mass, random))
	}

	/**
	 * A star's companions, if any: more often the heavier it is (a quarter of red dwarfs, half of Sun-like stars, most
	 * massive ones), mostly pairs, some triples and quadruples. Each lighter than the primary (a mass ratio uniform from
	 * a tenth), as old, on an orbit round those before it: separations log-normal about 30 AU, each outer one well wide
	 * of the inner (so the hierarchy holds).
	 */
	private fun companions(initial: Double, age: Double, mass: Double, random: SeededRandom): List<CompanionStar> {
		val chance = if (initial < 0.5) 0.25 else if (initial < 0.8) 0.4 else if (initial < 1.2) 0.46 else if (initial < 3.0) 0.6 else 0.8
		if (!random.chance(chance)) return emptyList()
		val roll = random.nextDouble()
		val count = if (roll < 0.75) 1 else if (roll < 0.95) 2 else 3
		val out = ArrayList<CompanionStar>()
		var inside = mass
		var a = 10.0.pow(1.5 + 1.2 * random.gaussian()).coerceIn(0.02, 5000.0)
		for (k in 1..count) {
			val m0 = (initial * random.range(0.1, 1.0)).coerceAtLeast(Stellar.LEAST_MASS)
			val now = Stellar.evolve(m0, age)
			val e = if (a < 0.1) 0.0 else random.range(0.0, 0.7)
			val orbit = KeplerOrbit(a, e, random.gaussian() * 0.3, random.range(0.0, 2 * PI), random.range(0.0, 2 * PI), random.range(0.0, 2 * PI),
				inside, now.mass)
			out += CompanionStar(k, m0, now.kind, now.mass, now.luminosity, now.radius, now.temperature, orbit)
			inside += now.mass
			a *= random.range(5.0, 30.0)
			if (a > 20_000.0) break
		}
		return out
	}

	/** Star [id], or null if there's none by that id. */
	fun star(id: Long): Star? {
		if (id == StarId.HOME) return home
		if (id == StarId.CORE) return coreStar
		return cell(StarId.cellX(id), StarId.cellY(id), StarId.cellZ(id)).getOrNull(StarId.index(id))
	}

	/**
	 * The home system's star: a Sun at about the Sun's place, where the stars are about [HOME_CROWDING] times as dense
	 * as round its ring on average: an arm's edge, as the Sun's on the Orion spur's, not in a star-forming knot.
	 */
	val home: Star by lazy {
		val rho = HOME_RADIUS * radius
		val densities = DoubleArray(720) { k -> val a = 2.0 * PI * k / 720; density(rho * cos(a), 0.0, rho * sin(a)) }
		val wanted = HOME_CROWDING * densities.average()
		val bestAngle = 2.0 * PI * densities.indices.minBy { abs(densities[it] - wanted) } / 720
		Star(StarId.HOME, rho, bestAngle, 0.0, 0.0, 0.0, 1.0, 4.6e9, StellarKind.MAIN_SEQUENCE, 1.0, 1.0, 1.0, 5778.0)
	}

	/** Star [star]'s place at time [t] (years), light years, into [out]. */
	fun position(star: Star, t: Double, out: DoubleArray) {
		val rate = angularRate(star.guidingRadius)
		val kappa = sqrt(2.0) * rate
		val phase = star.epicyclePhase
		val rho = star.guidingRadius + star.epicycle * (cos(kappa * t + phase) - cos(phase))
		val wobble = if (star.guidingRadius > 1e-9) 2.0 * rate / kappa * star.epicycle / star.guidingRadius * (sin(kappa * t + phase) - sin(phase)) else 0.0
		val phi = star.guidingAngle + rate * t - wobble
		out[0] = rho * cos(phi)
		out[1] = star.height
		out[2] = rho * sin(phi)
	}

	fun position(star: Star, t: Double): DoubleArray = DoubleArray(3).also { position(star, t, it) }

	/**
	 * The stars within [range] light years of ([x], [y], [z]) at time [t]: each cell their guiding centres may lie
	 * in (the place turned back by the rotation at each guiding radius it could have, with the epicycles' reach), its
	 * stars kept if their place now is in range. The home star too.
	 */
	fun near(x: Double, y: Double, z: Double, range: Double, t: Double = 0.0): List<Star> {
		val reach = range + 3.0 * parameters.epicycle * radius + cellSize
		val rho = sqrt(x * x + z * z)
		val phi = atan2(z, x)
		val keys = HashSet<Long>()
		// (Guiding radii it could have, each one's angle then turned back by its own rate: close enough together that,
		// between two, differential rotation over t has moved a guiding centre less than a cell.)
		val shear = run {
			val d = 0.5 * cellSize
			val g = maxOf(rho, d)
			abs(angularRate(g + d) - angularRate(maxOf(g - d, 1e-6))) / (2.0 * d) * (g + reach) * abs(t)
		}
		val step = minOf(cellSize, cellSize / maxOf(shear, 1e-12))
		val steps = minOf(MOST_STEPS, maxOf(1, ceil(2.0 * reach / step).toInt()))
		for (n in 0..steps) {
			val g = maxOf(0.0, rho - reach + 2.0 * reach * n / steps)
			val back = phi - angularRate(g) * t
			addCells(keys, g * cos(back), y, g * sin(back), reach)
		}
		val out = ArrayList<Star>()
		val at = DoubleArray(3)
		for (key in keys) for (star in cell(StarId.cellX(key), StarId.cellY(key), StarId.cellZ(key))) {
			position(star, t, at)
			val dx = at[0] - x
			val dy = at[1] - y
			val dz = at[2] - z
			if (dx * dx + dy * dy + dz * dz <= range * range) out += star
		}
		position(home, t, at)
		if ((at[0] - x).pow(2) + (at[1] - y).pow(2) + (at[2] - z).pow(2) <= range * range) out += home
		return out
	}

	/** The stars of the cells round [places] places in it, more of them where there are more stars: the same ones each time, each once. */
	fun sample(places: Int): Sequence<Star> {
		val random = SeededRandom(Hash.of(seed, 0x5A3BL))
		val out = DoubleArray(4)
		val seen = HashSet<Long>()
		return generateSequence {
			shape.sample(random, out)
			IntArray(3) { floor(out[it] * radius / cellSize).toInt() }
		}.take(places).filter { c -> c.all { it in -32768..32767 } && seen.add(StarId.of(c[0], c[1], c[2], 0)) }.flatMap { c -> cell(c[0], c[1], c[2]) }
	}

	private fun addCells(keys: MutableSet<Long>, x: Double, y: Double, z: Double, reach: Double) {
		val s = cellSize
		val r = (reach / s).let { ceil(it).toInt() }
		val cx = floor(x / s).toInt()
		val cy = floor(y / s).toInt()
		val cz = floor(z / s).toInt()
		// (Only those the sphere of reach touches: their nearest point within it.)
		for (i in -r..r) for (j in -r..r) for (k in -r..r) {
			val dx = maxOf(0.0, abs(i) - 1.0) * s
			val dy = maxOf(0.0, abs(j) - 1.0) * s
			val dz = maxOf(0.0, abs(k) - 1.0) * s
			if (dx * dx + dy * dy + dz * dz > reach * reach) continue
			val sx = cx + i
			val sy = cy + j
			val sz = cz + k
			if (sx < -32768 || sx > 32767 || sy < -32768 || sy > 32767 || sz < -32768 || sz > 32767) continue
			keys += StarId.of(sx, sy, sz, 0)
		}
	}

	/** The star nearest ([x], [y], [z]) at time [t], searching out to [most] light years; null if none that near. */
	fun nearest(x: Double, y: Double, z: Double, t: Double = 0.0, most: Double = 50.0 * cellSize): Star? {
		var range = cellSize
		val at = DoubleArray(3)
		while (range <= most * 2.0) {
			val found = near(x, y, z, minOf(range, most), t)
			if (found.isNotEmpty()) return found.minBy { star ->
				position(star, t, at)
				(at[0] - x).pow(2) + (at[1] - y).pow(2) + (at[2] - z).pow(2)
			}
			if (range >= most) break
			range *= 2.0
		}
		return null
	}

	private val systems = ConcurrentHashMap<Long, StarSystem>()

	/** Star [star]'s system (cached). */
	fun system(star: Star): StarSystem {
		systems[star.id]?.let { return it }
		if (systems.size > SYSTEM_CACHE) systems.clear()
		val death = deaths.of(star.id)
		wreck(star.id)?.takeIf { it.death.years <= years }?.let { wreck -> return wreck.system(star, years).also { systems[star.id] = it } }
		// (A white dwarf's burst leaves nothing round what was its companion.)
		val made = if (death != null && death.sort === DeathSort.BURST && death.years <= years) StarSystem(star, sectors.starName(star.id), emptyList(), emptyList(), this)
			else if (star.id == StarId.HOME) HomeSystem.of(this) else if (star.id == StarId.CORE) StarSystem(star, CORE_NAME, emptyList(), emptyList(), this)
			else StarSystem.generate(this, star)
		systems[star.id] = made
		return made
	}

	/** Its stars' catalogue designations ([Designation]). */
	val designation = Designation(this)

	/** Its sectors: named regions, and names for its stars ([Sectors]). */
	val sectors = Sectors(this)

	/** Star [star]'s sector's name. */
	fun sectorName(star: Star): String = sectors.of(star.id).let { sectors.name(it[0], it[1], it[2]) }

	/**
	 * Star [star]'s full name: its own (unique in its sector) and its sector's (unique in the galaxy), "Kalomir, Velar
	 * Tonis": so unique in the galaxy. (Its designation, [designation], is a shorter code for the same.)
	 */
	fun fullName(star: Star): String = if (star.id == StarId.HOME) "Sol" else if (star.id == StarId.CORE) CORE_NAME else "${sectors.starName(star.id)}, ${sectorName(star)}"

	/**
	 * The star named by [text], or null: a full name ("Kalomir, Velar Tonis"), a designation, a raw id
	 * ([StarId.format]) or "home"/"Sol". Read from the name itself: nothing is searched.
	 */
	fun lookup(text: String): Star? {
		val trimmed = text.trim()
		if (trimmed.equals("home", true) || trimmed.equals("sol", true)) return home
		if (',' in trimmed) {
			val sector = sectors.parse(trimmed.substringAfter(',')) ?: return null
			// (A system's star's name may end in its Greek letter: the system is the same.)
			val own = trimmed.substringBefore(',').trim().split(' ').first()
			return sectors.star(sector[0], sector[1], sector[2], own)?.let(::star)
		}
		val id = StarId.parse(trimmed) ?: designation.parse(trimmed) ?: return null
		return star(id)
	}

	/** The natural wormholes between stars ([Wormholes]). */
	val wormholes = Wormholes(this)

	companion object {
		/** Stars per cell aimed at, at the densest place. */
		const val PER_CELL = 32.0

		/** The central black hole's name. */
		const val CORE_NAME = "Galactic Core"

		/** The rotation curve's core, a fraction of the radius. */
		const val CORE = 0.05

		/** Where the home star is, a fraction of the radius (the Sun's 26,000 light years of 50,000). */
		const val HOME_RADIUS = 0.52

		/** How much denser than its ring's average the home star's place is. */
		const val HOME_CROWDING = 1.5

		/** The most guiding radii a lookup tries (a guard for lookups very far in time). */
		private const val MOST_STEPS = 4096

		private const val CELL_CACHE = 50_000
		private const val SYSTEM_CACHE = 10_000
	}
}
