package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarHistory
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StarSystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Stellar
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stars' lives (docs/space.md): their stages, their ages by place, and what they've done to their planets. */
class StarsLivesTest {
	private val galaxy = Galaxy(GalaxyParameters(42L, stars = 1e5))

	private fun star(mass: Double, life: Double, n: Int = 0): Star {
		val age = life * Stellar.lifetime(mass)
		val now = Stellar.evolve(mass, age)
		return Star(StarId.of(3, 0, 5, n), 100.0, 0.0, 0.0, 0.0, 0.0, mass, age, now.kind, now.mass, now.luminosity, now.radius, now.temperature)
	}

	/** What's round 300 stars of [mass], [life] of the way through theirs. */
	private fun systems(mass: Double, life: Double): List<StarSystem> = (0 until 300).map { StarSystem.generate(galaxy, star(mass, life, it)) }

	@Test
	fun starsGoThroughTheirStages() {
		fun stages(mass: Double) = (0..4000).map { Stellar.evolve(mass, it / 3000.0 * Stellar.lifetime(mass)).kind }.distinct()
		assertEquals(listOf(StellarKind.NEWBORN, StellarKind.MAIN_SEQUENCE, StellarKind.SUPERGIANT, StellarKind.NEUTRON_STAR), stages(15.0))
		assertEquals(listOf(StellarKind.NEWBORN, StellarKind.MAIN_SEQUENCE, StellarKind.STRIPPED, StellarKind.BLACK_HOLE), stages(40.0))
		assertEquals(listOf(StellarKind.NEWBORN, StellarKind.MAIN_SEQUENCE, StellarKind.GIANT, StellarKind.WHITE_DWARF), stages(1.0))
		assertEquals(StellarKind.MAIN_SEQUENCE, Stellar.evolve(0.3, Stellar.GALAXY_AGE).kind)

		val sun = Stellar.evolve(1.0, 4.6e9)
		assertEquals(1.0, sun.luminosity, 0.01)
		assertEquals(1.0, sun.radius, 0.01)
		assertEquals(5778.0, sun.temperature, 20.0)
		val swollen = Stellar.evolve(1.0, 0.99999e10)
		println("The Sun at its end: ${swollen.radius} solar radii, ${swollen.luminosity} suns, ${swollen.temperature} K")
		assertEquals(1.0, swollen.radius * StarHistory.SOLAR_RADIUS, 0.05)
		assertTrue(swollen.luminosity in 2000.0..8000.0 && swollen.temperature in 3000.0..3800.0)
		assertEquals(4.0, Stellar.evolve(15.0, 0.99999 * Stellar.lifetime(15.0)).radius * StarHistory.SOLAR_RADIUS, 0.2)
		// (None grows suddenly brighter or dimmer within its last stage.)
		val end = (0..1000).map { Stellar.evolve(1.0, (0.9 + 0.0999 * it / 1000) * 1e10).luminosity }
		assertTrue(end.zipWithNext().all { (a, b) -> b / a in 0.9..1.1 }, "a giant's light jumps")
	}

	@Test
	fun youngStarsAreWhereTheyAreBorn() {
		fun ages(youth: Double, births: Double) = SeededRandom(5).let { random -> List(20_000) { Stellar.age(youth, births, random) } }
		val knot = ages(0.8, 1.0)
		val bulge = ages(0.0, 0.0)
		println("New: ${knot.count { it < 5e7 }} of a knot's 20,000, ${bulge.count { it < 5e7 }} of a bulge's")
		assertTrue(knot.count { it < 5e7 } in 5500..6500)
		assertTrue(bulge.all { it in 6e9..Stellar.GALAXY_AGE })
		assertTrue((knot + bulge).all { it in 0.0..Stellar.GALAXY_AGE })

		// (In a galaxy: those alive that'll explode are where births are, far more than stars in all are.)
		// (Few live long enough to be found: a good part of a whole galaxy's looked through.)
		val galaxy = Galaxy(GalaxyParameters(42L, stars = 1e6))
		val r = galaxy.radius
		val stars = galaxy.sample(400_000).toList()
		fun births(s: Star) = galaxy.position(s, 0.0).let { galaxy.shape.births(it[0] / r, it[1] / r, it[2] / r) }
		val heavy = stars.filter { it.initialMass >= Stellar.SUPERNOVA_MASS && !it.kind.remnant }
		println("${stars.size} stars, births ${stars.map(::births).average()}; heavy and alive ${heavy.size}, births ${heavy.map(::births).average()}; kinds ${stars.groupingBy { it.kind.id }.eachCount()}")
		assertTrue(heavy.size >= 3, "only ${heavy.size} heavy stars alive")
		assertTrue(heavy.map(::births).average() > 1.5 * stars.map(::births).average())
	}

	@Test
	fun planetsHaveBeenThroughWhatTheirStarHas() {
		val before = systems(1.0, 0.46)
		assertTrue(before.any { s -> s.bodies.any { it.planetClass == PlanetClass.M } })

		val dead = systems(1.0, 1.15)
		val history = StarHistory(dead[0].star, false)
		println("Round a white dwarf: swallowed to ${history.swallowed} AU, widened ${history.widened}; ${dead.flatMap { it.bodies }.groupingBy { it.planetClass.letter }.eachCount()}")
		assertEquals(1.5, history.swallowed, 0.1)
		assertTrue(history.widened in 1.7..2.1)
		assertTrue(dead.any { it.planets.isNotEmpty() })
		for (system in dead) for (planet in system.planets) {
			val formed = planet.orbit.a / history.widened
			assertTrue(formed * (1.0 - planet.orbit.e) > history.swallowed, "$planet should have been swallowed, $formed AU out")
			if (history.hottest(formed) > 900.0) assertTrue((listOf(planet) + planet.moons).all { it.build.giant || it.planetClass == PlanetClass.D }, "$planet should be a cinder")
			assertEquals(planet.path, "${system.planets.indexOf(planet) + 1}")
			assertTrue(planet.moons.all { it.path.startsWith("${planet.path}.") })
		}
		assertTrue(dead.sumOf { it.planets.size } < 0.8 * before.sumOf { it.planets.size })

		val newborn = systems(1.0, 1e-4)
		assertTrue(newborn.flatMap { it.bodies }.filter { !it.build.giant }.all { it.planetClass == PlanetClass.Y || it.mass <= 0.08 && it.planetClass == PlanetClass.D })
		assertTrue(newborn.any { s -> s.bodies.any { it.planetClass == PlanetClass.Y } })

		for (mass in listOf(15.0, 40.0)) {
			val exploded = systems(mass, 1.5)
			assertTrue(exploded.any { it.planets.isNotEmpty() })
			assertTrue(exploded.sumOf { it.planets.size } < 200)
			assertTrue(exploded.flatMap { it.planets }.none { it.build.giant }, "a giant round what exploded")
		}
		assertTrue(abs(StarHistory(galaxy.home, false).widened - 1.0) < 1e-9)
	}
}
