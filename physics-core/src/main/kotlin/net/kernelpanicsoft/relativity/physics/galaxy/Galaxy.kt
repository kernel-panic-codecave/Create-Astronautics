package net.kernelpanicsoft.relativity.physics.galaxy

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
 * would be 600 light years of sectors).
 */
class GalaxyParameters(
	val seed: Long,
	val preset: GalaxyPreset = GalaxyPresets.MILKY_WAY,
	stars: Double = 1e4,
	radius: Double? = null,
	val rotationPeriod: Double = 2.3e8,
	val epicycle: Double = 0.0,
) {
	val stars: Double = stars.coerceIn(1.0, GalaxyPresets.MILKY_WAY_STARS)
	val radius: Double = radius ?: (GalaxyPresets.MILKY_WAY_RADIUS_LY * (this.stars / GalaxyPresets.MILKY_WAY_STARS).pow(1.0 / 3.0))
}

/**
 * A galaxy, generated on demand: its stars from its density, sector by sector, each sector's from a hash of the seed and
 * its place (so the same everywhere, in any order, on any thread), and their motion on rails from one galactic clock.
 *
 * Coordinates: light years from the centre, the disk in the x-z plane, y its axis. Time: years. Stars turn round the
 * centre at their guiding radius' angular rate (a rotation curve flat outside its core) with a small epicycle; their
 * heights stay as generated (no vertical oscillation yet).
 *
 * Thread-safe: generation is pure, the sector cache concurrent.
 */
class Galaxy(val parameters: GalaxyParameters) {
	val seed = parameters.seed
	val radius = parameters.radius
	val shape: GalaxyShape = parameters.preset.shape(seed)

	/** Stars per cubic light year at the densest place (an upper bound). */
	private val peakDensity = parameters.stars * shape.peak / (radius * radius * radius)

	/**
	 * The sectors' side, light years: about [PER_SECTOR] stars at the densest place, at least the radius over 30000 (so
	 * sector coordinates fit their 16 bits) and at most a twentieth of the radius (so the density is sampled finely).
	 */
	val sectorSize: Double = ((PER_SECTOR / peakDensity).pow(1.0 / 3.0)).coerceIn(radius / 30_000.0, radius / 20.0)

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

	private val sectors = ConcurrentHashMap<Long, List<Star>>()

	/** The stars of sector ([sx], [sy], [sz]) (cached). */
	fun sector(sx: Int, sy: Int, sz: Int): List<Star> {
		val key = StarId.of(sx, sy, sz, 0)
		sectors[key]?.let { return it }
		if (sectors.size > SECTOR_CACHE) sectors.clear()
		val made = generate(sx, sy, sz)
		sectors[key] = made
		return made
	}

	private fun generate(sx: Int, sy: Int, sz: Int): List<Star> {
		val random = SeededRandom(Hash.of(seed, sx.toLong(), sy.toLong(), sz.toLong()))
		val s = sectorSize
		val x0 = sx * s
		val y0 = sy * s
		val z0 = sz * s
		// (Its expected count: the density sampled on a 4 x 4 x 4 grid through it; the most for rejection.)
		var sum = 0.0
		var most = 0.0
		for (i in 0 until 4) for (j in 0 until 4) for (k in 0 until 4) {
			val d = density(x0 + (i + 0.5) * s / 4, y0 + (j + 0.5) * s / 4, z0 + (k + 0.5) * s / 4)
			sum += d
			most = maxOf(most, d)
		}
		val expected = sum / 64.0 * s * s * s
		// (At most 255: a designation holds a sector's index in 8 bits. About 32 is the most expected anywhere.)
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
		val age = random.range(0.0, Stellar.GALAXY_AGE)
		val now = Stellar.evolve(initial, age)
		val wander = parameters.epicycle * radius * minOf(abs(random.gaussian()), 3.0)
		return Star(id, sqrt(x * x + z * z), atan2(z, x), y, wander, 2.0 * PI * random.nextDouble(),
			initial, age, now.kind, now.mass, now.luminosity, now.radius, now.temperature)
	}

	/** Star [id], or null if there's none by that id. */
	fun star(id: Long): Star? {
		if (id == StarId.HOME) return home
		return sector(StarId.sectorX(id), StarId.sectorY(id), StarId.sectorZ(id)).getOrNull(StarId.index(id))
	}

	/** The home system's star: a Sun at about the Sun's place, on the densest part of the ring there. */
	val home: Star by lazy {
		val rho = HOME_RADIUS * radius
		var bestAngle = 0.0
		var best = -1.0
		for (k in 0 until 720) {
			val a = 2.0 * PI * k / 720
			val d = density(rho * cos(a), 0.0, rho * sin(a))
			if (d > best) { best = d; bestAngle = a }
		}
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
	 * The stars within [range] light years of ([x], [y], [z]) at time [t]: each sector their guiding centres may lie
	 * in (the place turned back by the rotation at each guiding radius it could have, with the epicycles' reach), its
	 * stars kept if their place now is in range. The home star too.
	 */
	fun near(x: Double, y: Double, z: Double, range: Double, t: Double = 0.0): List<Star> {
		val reach = range + 3.0 * parameters.epicycle * radius + sectorSize
		val rho = sqrt(x * x + z * z)
		val phi = atan2(z, x)
		val keys = HashSet<Long>()
		// (Guiding radii it could have, each one's angle then turned back by its own rate: close enough together that,
		// between two, differential rotation over t has moved a guiding centre less than a sector.)
		val shear = run {
			val d = 0.5 * sectorSize
			val g = maxOf(rho, d)
			abs(angularRate(g + d) - angularRate(maxOf(g - d, 1e-6))) / (2.0 * d) * (g + reach) * abs(t)
		}
		val step = minOf(sectorSize, sectorSize / maxOf(shear, 1e-12))
		val steps = minOf(MOST_STEPS, maxOf(1, ceil(2.0 * reach / step).toInt()))
		for (n in 0..steps) {
			val g = maxOf(0.0, rho - reach + 2.0 * reach * n / steps)
			val back = phi - angularRate(g) * t
			addSectors(keys, g * cos(back), y, g * sin(back), reach)
		}
		val out = ArrayList<Star>()
		val at = DoubleArray(3)
		for (key in keys) for (star in sector(StarId.sectorX(key), StarId.sectorY(key), StarId.sectorZ(key))) {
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

	private fun addSectors(keys: MutableSet<Long>, x: Double, y: Double, z: Double, reach: Double) {
		val s = sectorSize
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
	fun nearest(x: Double, y: Double, z: Double, t: Double = 0.0, most: Double = 50.0 * sectorSize): Star? {
		var range = sectorSize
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
		val made = if (star.id == StarId.HOME) HomeSystem.of(this) else StarSystem.generate(this, star)
		systems[star.id] = made
		return made
	}

	/** Its stars' catalogue designations ([Designation]). */
	val designation = Designation(this)

	/** Star [star]'s full name: its system's generated name and its designation (unique: the designation is its id). */
	fun fullName(star: Star): String = if (star.id == StarId.HOME) "Sol" else "${StarSystem.nameOf(this, star)} ${designation.of(star.id)}"

	/** The star named by [text]: a designation, a full name ending in one, a raw id ([StarId.format]) or "home"; or null. */
	fun lookup(text: String): Star? {
		val trimmed = text.trim()
		val id = StarId.parse(trimmed) ?: designation.parse(trimmed) ?: designation.parse(trimmed.substringAfterLast(' ')) ?: return null
		return star(id)
	}

	/** The natural wormholes between stars ([Wormholes]). */
	val wormholes = Wormholes(this)

	companion object {
		/** Stars per sector aimed at, at the densest place. */
		const val PER_SECTOR = 32.0

		/** The rotation curve's core, a fraction of the radius. */
		const val CORE = 0.05

		/** Where the home star is, a fraction of the radius (the Sun's 26,000 light years of 50,000). */
		const val HOME_RADIUS = 0.52

		/** The most guiding radii a lookup tries (a guard for lookups very far in time). */
		private const val MOST_STEPS = 4096

		private const val SECTOR_CACHE = 50_000
		private const val SYSTEM_CACHE = 10_000
	}
}
