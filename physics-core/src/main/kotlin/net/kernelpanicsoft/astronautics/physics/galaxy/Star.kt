package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What a star is now: a main-sequence star of some spectral class, a giant near its life's end, or what it left behind.
 * Each kind knows its own name and symbol (no `when` over kinds: a new kind is another instance).
 */
class StellarKind(val id: String, val description: String, val remnant: Boolean, private val planetsFor: (Double) -> Double) {
	/** How many planets a star of this kind and [mass] (solar masses) has on average. */
	fun meanPlanets(mass: Double): Double = planetsFor(mass)

	companion object {
		// (Main sequence: most round Sun-like stars, fewer round the dimmest and the brightest.)
		val MAIN_SEQUENCE = StellarKind("main_sequence", "a main-sequence star", false) { m -> 1.5 + 5.0 * exp(-0.5 * (ln(m) / 0.9).pow(2)) }
		val GIANT = StellarKind("giant", "a giant, near the end of its life", false) { 3.0 }
		val WHITE_DWARF = StellarKind("white_dwarf", "a white dwarf", true) { 1.0 }
		val NEUTRON_STAR = StellarKind("neutron_star", "a neutron star", true) { 0.3 }
		val BLACK_HOLE = StellarKind("black_hole", "a stellar black hole", true) { 0.5 }
	}
}

/** A spectral class by surface temperature (K): its letter and the coolest temperature it covers. */
class SpectralClass(val letter: Char, val coolest: Double) {
	companion object {
		/** Hottest first. */
		val ALL = listOf(
			SpectralClass('O', 30_000.0), SpectralClass('B', 10_000.0), SpectralClass('A', 7_500.0), SpectralClass('F', 6_000.0),
			SpectralClass('G', 5_200.0), SpectralClass('K', 3_700.0), SpectralClass('M', 0.0),
		)

		fun of(temperature: Double): SpectralClass = ALL.first { temperature >= it.coolest }
	}
}

/**
 * A star of a galaxy. [id] names it for good (its cell and place in it: [StarId]). Its motion round the galaxy is
 * on rails ([Galaxy.position]): [guidingRadius], [guidingAngle] and [height] where its guiding centre is at time 0 (light
 * years and radians, the disk in the x-z plane), an epicycle of [epicycle] light years at phase [epicyclePhase].
 *
 * [mass] in solar masses (now: a remnant's), [initialMass] at birth, [age] in years, [luminosity] in suns, [radius] in
 * solar radii (a remnant's tiny one, kilometres' worth), [temperature] in kelvin.
 */
class Star(
	val id: Long,
	val guidingRadius: Double,
	val guidingAngle: Double,
	val height: Double,
	val epicycle: Double,
	val epicyclePhase: Double,
	val initialMass: Double,
	val age: Double,
	val kind: StellarKind,
	val mass: Double,
	val luminosity: Double,
	val radius: Double,
	val temperature: Double,
	/** Its companions, if it's a binary, triple or more: each round all those before it (its primary first). */
	val companions: List<CompanionStar> = emptyList(),
) {
	/** How many stars the system has (1 single, 2 binary, 3 triple...). */
	val multiplicity: Int get() = 1 + companions.size

	/** Its stars' light together, suns. */
	val totalLuminosity: Double get() = luminosity + companions.sumOf { it.luminosity }

	/** Its stars' mass together, suns. */
	val totalMass: Double get() = mass + companions.sumOf { it.mass }

	/** Its spectral class (from its surface temperature). */
	val spectralClass: SpectralClass get() = SpectralClass.of(temperature)

	/** Its colour as 0xRRGGBB (a black body at its [temperature]). */
	val colour: Int get() = Stellar.blackBodyColour(temperature)

	/** Its seed: what its system is generated from. */
	fun seed(galaxySeed: Long): Long = Hash.of(galaxySeed, 0x5757L, id)

	override fun toString(): String = "Star(${StarId.format(id)}, ${kind.id}, %.2f Msun, %.0f K)".format(mass, temperature)
}

/**
 * A companion star: born with [initialMass] (the primary's age), now [kind], [mass], [luminosity], [radius],
 * [temperature]; its [orbit] round the barycentre of the stars before it (AU, years). [letter] is its place: 1 Beta,
 * 2 Gamma...
 */
class CompanionStar(val letter: Int, val initialMass: Double, val kind: StellarKind, val mass: Double, val luminosity: Double,
	val radius: Double, val temperature: Double, val orbit: KeplerOrbit) {
	val spectralClass: SpectralClass get() = SpectralClass.of(temperature)
	val colour: Int get() = Stellar.blackBodyColour(temperature)
}

/** Greek letters for a system's stars: the primary Alpha, then Beta, Gamma... */
object Greek {
	private val letters = listOf("Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta", "Eta", "Theta")

	fun of(index: Int): String = letters.getOrElse(index) { "${index + 1}" }
}

/** Stellar physics, rough but monotone: the initial mass function, lifetimes, luminosity, radius and colour. */
object Stellar {
	const val LEAST_MASS = 0.08
	const val MOST_MASS = 150.0

	/** How old the oldest stars are, in years. */
	const val GALAXY_AGE = 1.2e10

	/** A black hole's horizon, 2GM/c², in solar radii a solar mass. */
	const val HORIZON_PER_SUN = 4.24e-6

	/** An initial mass (solar masses) from Kroupa's mass function: dN/dM ∝ M^-1.3 below half a sun, M^-2.3 above. */
	fun initialMass(random: SeededRandom): Double {
		// (The two segments' shares of the stars: ∫ of each power law, joined continuously at 0.5.)
		val low = segment(LEAST_MASS, 0.5, 1.3)
		val high = 0.5.pow(-1.3) / 0.5.pow(-2.3) * segment(0.5, MOST_MASS, 2.3)
		val u = random.nextDouble()
		return if (u < low / (low + high)) inverse(LEAST_MASS, 0.5, 1.3, random.nextDouble()) else inverse(0.5, MOST_MASS, 2.3, random.nextDouble())
	}

	private fun segment(from: Double, to: Double, alpha: Double) = (to.pow(1.0 - alpha) - from.pow(1.0 - alpha)) / (1.0 - alpha)

	private fun inverse(from: Double, to: Double, alpha: Double, u: Double): Double {
		val a = from.pow(1.0 - alpha)
		val b = to.pow(1.0 - alpha)
		return (a + u * (b - a)).pow(1.0 / (1.0 - alpha))
	}

	/** A star's main-sequence lifetime in years (the Sun's ten billion). */
	fun lifetime(mass: Double): Double = 1e10 * mass.pow(-2.5)

	/** Main-sequence luminosity in suns. */
	fun luminosity(mass: Double): Double = if (mass < 0.43) 0.23 * mass.pow(2.3) else mass.pow(3.5)

	/** Main-sequence radius in solar radii. */
	fun radius(mass: Double): Double = if (mass < 1.0) mass.pow(0.8) else mass.pow(0.57)

	/** Surface temperature (K) from luminosity and radius (the Sun's 5778 K at 1, 1). */
	fun temperature(luminosity: Double, radius: Double): Double = 5778.0 * (luminosity / (radius * radius)).pow(0.25)

	/** A star of [initialMass] at [age]: what it is now, and its mass, luminosity, radius and temperature. */
	fun evolve(initialMass: Double, age: Double): Evolved {
		val life = lifetime(initialMass)
		if (age < 0.9 * life) {
			val l = luminosity(initialMass)
			val r = radius(initialMass)
			return Evolved(StellarKind.MAIN_SEQUENCE, initialMass, l, r, temperature(l, r))
		}
		if (age < life) {
			// (Its last tenth: swollen and cooler, much brighter.)
			val l = luminosity(initialMass) * 100.0
			val r = radius(initialMass) * 60.0
			return Evolved(StellarKind.GIANT, initialMass, l, r, temperature(l, r))
		}
		// (Its remnant, by its birth mass; it cools as it ages.)
		val since = age - life
		if (initialMass < 8.0) {
			val m = minOf(1.35, 0.08 * initialMass + 0.45)
			val t = 25_000.0 * (1.0 + since / 1e8).pow(-0.4) + 3_000.0
			val r = 0.0126 * m.pow(-1.0 / 3.0)
			return Evolved(StellarKind.WHITE_DWARF, m, (r * r) * (t / 5778.0).pow(4), r, t)
		}
		if (initialMass < 25.0) return Evolved(StellarKind.NEUTRON_STAR, 1.4, 1e-6, 1.6e-5, 600_000.0 * (1.0 + since / 1e6).pow(-0.25))
		val m = maxOf(3.0, 0.3 * initialMass)
		// (A black hole: no light of its own; its radius the horizon's, 2GM/c² ≈ 4.2e-6 solar radii a solar mass.)
		return Evolved(StellarKind.BLACK_HOLE, m, 0.0, HORIZON_PER_SUN * m, 0.0)
	}

	class Evolved(val kind: StellarKind, val mass: Double, val luminosity: Double, val radius: Double, val temperature: Double)

	/** A black body's colour at [temperature] K, as 0xRRGGBB (Tanner Helland's fit; black for 0). */
	fun blackBodyColour(temperature: Double): Int {
		if (temperature <= 0.0) return 0
		val t = temperature / 100.0
		val red = if (t <= 66.0) 255.0 else 329.698727446 * (t - 60.0).pow(-0.1332047592)
		val green = if (t <= 66.0) 99.4708025861 * ln(t) - 161.1195681661 else 288.1221695283 * (t - 60.0).pow(-0.0755148492)
		val blue = if (t >= 66.0) 255.0 else if (t <= 19.0) 0.0 else 138.5177312231 * ln(t - 10.0) - 305.0447927307
		fun c(v: Double) = v.coerceIn(0.0, 255.0).toInt()
		return (c(red) shl 16) or (c(green) shl 8) or c(blue)
	}

	/** The distance (in AU) at which a star of [luminosity] warms a planet as the Sun warms the Earth. */
	fun earthLike(luminosity: Double): Double = sqrt(luminosity)
}

/**
 * A star's lasting name: its cell's coordinates (16 bits each, offset by 32768) and its index there (16 bits). The
 * home star has its own ([HOME]).
 */
object StarId {
	const val HOME = -1L

	/** The galaxy's central black hole's id (Galaxy.core): not a star, but a cell's seed like one. */
	const val CORE = -2L

	/** No star's: the End, where the home system's own wormhole leads (Wormholes.toTheEnd). */
	const val END = -3L

	fun of(sx: Int, sy: Int, sz: Int, index: Int): Long =
		((sx + 32768).toLong() shl 48) or ((sy + 32768).toLong() shl 32) or ((sz + 32768).toLong() shl 16) or index.toLong()

	fun cellX(id: Long) = ((id ushr 48) and 0xFFFF).toInt() - 32768
	fun cellY(id: Long) = ((id ushr 32) and 0xFFFF).toInt() - 32768
	fun cellZ(id: Long) = ((id ushr 16) and 0xFFFF).toInt() - 32768
	fun index(id: Long) = (id and 0xFFFF).toInt()

	/** Its cell's key (the id with the index cleared). */
	fun cell(id: Long) = id and 0xFFFF.toLong().inv()

	/** Readable: "home", "core", "end", or "x.y.z-index". */
	fun format(id: Long): String = if (id == HOME) "home" else if (id == CORE) "core" else if (id == END) "end" else "${cellX(id)}.${cellY(id)}.${cellZ(id)}-${index(id)}"

	/** The id [text] names ([format]'s), or null. */
	fun parse(text: String): Long? {
		if (text == "home") return HOME
		if (text == "core") return CORE
		val dash = text.lastIndexOf('-')
		if (dash <= 0) return null
		val parts = text.substring(0, dash).split('.')
		if (parts.size != 3) return null
		val (x, y, z) = parts.map { it.toIntOrNull() ?: return null }
		val i = text.substring(dash + 1).toIntOrNull() ?: return null
		if (listOf(x, y, z).any { it < -32768 || it > 32767 } || i !in 0..0xFFFF) return null
		return of(x, y, z, i)
	}
}
