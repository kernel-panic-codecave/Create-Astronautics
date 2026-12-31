package net.kernelpanicsoft.astronautics.physics.galaxy

/**
 * What [star]'s life has done to its planets so far (docs/space.md, Stars' lives): those round it alone, or round it and its companions
 * together ([all]). Distances in AU, light in suns.
 */
class StarHistory(private val star: Star, private val all: Boolean) {
	private val births: List<Double> = listOf(star.initialMass) + if (all) star.companions.map { it.initialMass } else emptyList()

	private val most: List<Pair<Double, Double>> = births.map { Stellar.most(it, star.age) }

	/** The light it began with, that its planets formed by. */
	val born: Double = births.sumOf { Stellar.luminosity(it) }

	/** The brightest it's been. */
	private val brightest: Double = maxOf(most.sumOf { it.first }, born)

	/** Whatever came this near has gone into it as it swelled: its biggest, and as far again by half as its tides reach. */
	val swallowed: Double = SWALLOWS * most.maxOf { it.second } * SOLAR_RADIUS

	/** How many times farther out its planets are than they formed: as much as it's grown lighter, slowly. */
	val widened: Double = births.sum() / if (all) star.totalMass else star.mass

	/** The most a body [a] AU out (as formed) has been warmed (K, [PlanetClass.equilibrium]). */
	fun hottest(a: Double): Double = PlanetClass.equilibrium(brightest, a)

	/** How wet a body of [mass] that formed with [water] still is, having been as warm as [worst]: its seas boiled away, if it's been hot. */
	fun water(water: Double, mass: Double, worst: Double): Double = if (star.kind.ending && PlanetClass.surface(mass, worst) > BOILS) DRIED * water else water

	/** The class of a body, by what it is now ([PlanetClasses.of]) and what it's been through: burnt bare; or, round a newborn star, molten yet. */
	fun classOf(classes: PlanetClasses, build: BodyBuild, mass: Double, temperature: Double, water: Double, pick: Long, worst: Double): PlanetClass {
		if (star.kind === StellarKind.NEWBORN) {
			val heavy = if (build.giant || mass <= KEEPS_AIR) mass else maxOf(mass, MOLTEN_MASS)
			return classes.of(build, heavy, maxOf(temperature, MOLTEN), water, pick)
		}
		return classes.of(build, mass, temperature, water, pick, burnt = star.kind.ending && worst > BURNT)
	}

	companion object {
		/** The Sun's radius, AU. */
		const val SOLAR_RADIUS = 0.00465

		private const val SWALLOWS = 1.5

		/** Over this (K, its ground's) seas boil; how much is left of them. */
		private const val BOILS = 370.0
		private const val DRIED = 0.2

		/** Over this (K, by its star's light) a world's air is blown off and its ground melted. */
		private const val BURNT = 900.0

		/** How hot a half-made world is (K); the least mass that keeps air, and the least of those as hot that's molten under it. */
		private const val MOLTEN = 1200.0
		private const val KEEPS_AIR = 0.08
		private const val MOLTEN_MASS = 1.6
	}
}
