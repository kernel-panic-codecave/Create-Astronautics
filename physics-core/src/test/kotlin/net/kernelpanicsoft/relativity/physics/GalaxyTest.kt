package net.kernelpanicsoft.relativity.physics

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import net.kernelpanicsoft.relativity.physics.galaxy.Galaxy
import net.kernelpanicsoft.relativity.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.relativity.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.relativity.physics.galaxy.KeplerOrbit
import net.kernelpanicsoft.relativity.physics.galaxy.PlanetClass
import net.kernelpanicsoft.relativity.physics.galaxy.SeededRandom
import net.kernelpanicsoft.relativity.physics.galaxy.StarId
import net.kernelpanicsoft.relativity.physics.galaxy.Stellar
import net.kernelpanicsoft.relativity.physics.galaxy.StellarKind
import net.kernelpanicsoft.relativity.physics.galaxy.Wormholes

class GalaxyTest {
	private fun small(preset: String = "milky_way", seed: Long = 42L) =
		Galaxy(GalaxyParameters(seed, GalaxyPresets.byId(preset)!!, stars = 1e4))

	/** Every star of a galaxy, sector by sector over its whole box (small galaxies only). */
	private fun everyStar(galaxy: Galaxy, height: Double = 0.4): Int {
		val s = galaxy.sectorSize
		val n = ceil(1.6 * galaxy.radius / s).toInt()
		val ny = ceil(height * galaxy.radius / s).toInt()
		var count = 0
		for (x in -n until n) for (y in -ny until ny) for (z in -n until n) count += galaxy.sector(x, y, z).size
		return count
	}

	@Test
	fun theSameSeedMakesTheSameStars() {
		val a = small().sector(3, 0, -2)
		val b = small().sector(3, 0, -2)
		assertEquals(a.size, b.size)
		for (i in a.indices) {
			assertEquals(a[i].id, b[i].id)
			assertEquals(a[i].mass, b[i].mass)
			assertEquals(a[i].guidingRadius, b[i].guidingRadius)
		}
		assertTrue(small(seed = 7L).sector(3, 0, -2).map { it.mass } != a.map { it.mass } || a.isEmpty())
	}

	@Test
	fun aGalaxyHasAboutItsStars() {
		for (preset in listOf("milky_way", "elliptical", "ring", "irregular")) {
			val galaxy = small(preset)
			val count = everyStar(galaxy, if (preset == "elliptical") 1.2 else 0.4)
			println("$preset: ${count} stars of 10000, sector ${"%.2f".format(galaxy.sectorSize)} ly, radius ${"%.1f".format(galaxy.radius)} ly")
			assertTrue(abs(count - 1e4) < 1e3, "$preset: $count stars, wanted about 10000")
		}
	}

	@Test
	fun theMilkyWayScaleIsLazy() {
		// (A Milky Way: only the sectors near a place are made.)
		val galaxy = Galaxy(GalaxyParameters(1L, GalaxyPresets.MILKY_WAY, stars = GalaxyPresets.MILKY_WAY_STARS))
		val home = galaxy.position(galaxy.home, 0.0)
		val near = galaxy.near(home[0], home[1], home[2], 20.0)
		println("Milky Way: radius ${galaxy.radius} ly, sector ${"%.2f".format(galaxy.sectorSize)} ly; ${near.size} stars within 20 ly of home")
		assertTrue(near.size in 20..2000, "${near.size} stars within 20 ly")
	}

	@Test
	fun starsAreFoundWhereTheyHaveMoved() {
		val galaxy = small()
		val stars = galaxy.near(galaxy.radius * 0.4, 0.0, 0.0, 15.0)
		assertTrue(stars.isNotEmpty())
		for (t in listOf(0.0, 1e6, 5e7, 3e8)) for (star in stars.take(20)) {
			val at = galaxy.position(star, t)
			val found = galaxy.near(at[0], at[1], at[2], 1.0, t)
			assertTrue(found.any { it.id == star.id }, "star ${StarId.format(star.id)} not found at its place at t = $t")
		}
	}

	@Test
	fun starIdsRoundTrip() {
		val id = StarId.of(-123, 45, 32767, 789)
		assertEquals(-123, StarId.sectorX(id))
		assertEquals(45, StarId.sectorY(id))
		assertEquals(32767, StarId.sectorZ(id))
		assertEquals(789, StarId.index(id))
		assertEquals(id, StarId.parse(StarId.format(id)))
		assertEquals(StarId.HOME, StarId.parse("home"))
		val galaxy = small()
		val star = galaxy.near(galaxy.radius * 0.3, 0.0, 0.0, 10.0).first()
		assertEquals(star.mass, assertNotNull(galaxy.star(star.id)).mass)
	}

	@Test
	fun massesFollowTheMassFunction() {
		val random = SeededRandom(3)
		val masses = List(100_000) { Stellar.initialMass(random) }
		val low = masses.count { it < 0.5 } / masses.size.toDouble()
		val mean = masses.average()
		println("IMF: below half a sun ${"%.3f".format(low)}, mean ${"%.3f".format(mean)}")
		assertTrue(low in 0.7..0.9)
		assertTrue(mean in 0.3..0.8)
		assertTrue(masses.all { it >= Stellar.LEAST_MASS && it <= Stellar.MOST_MASS })
	}

	@Test
	fun oldMassiveStarsAreRemnants() {
		assertEquals(StellarKind.MAIN_SEQUENCE, Stellar.evolve(1.0, 4.6e9).kind)
		assertEquals(StellarKind.WHITE_DWARF, Stellar.evolve(2.0, 1e10).kind)
		assertEquals(StellarKind.NEUTRON_STAR, Stellar.evolve(12.0, 1e9).kind)
		assertEquals(StellarKind.BLACK_HOLE, Stellar.evolve(40.0, 1e9).kind)
	}

	@Test
	fun keplerOrbitsAreKeplers() {
		val earth = KeplerOrbit(1.0, 0.0167, 0.0, 0.0, 1.8, 0.3, 1.0)
		assertEquals(1.0, earth.period, 1e-9)
		val start = DoubleArray(3)
		val year = DoubleArray(3)
		earth.position(0.0, start)
		earth.position(1.0, year)
		for (k in 0..2) assertEquals(start[k], year[k], 1e-9)
		val eccentric = KeplerOrbit(2.0, 0.5, 0.3, 1.0, 0.5, 0.0, 1.0)
		val at = DoubleArray(3)
		eccentric.position(0.0, at)
		assertEquals(1.0, sqrt(at[0] * at[0] + at[1] * at[1] + at[2] * at[2]), 1e-9)
		eccentric.position(eccentric.period / 2.0, at)
		assertEquals(3.0, sqrt(at[0] * at[0] + at[1] * at[1] + at[2] * at[2]), 1e-9)
	}

	@Test
	fun theHomeSystemIsOurs() {
		val galaxy = small()
		val system = galaxy.system(galaxy.home)
		assertEquals("Sol", system.name)
		val earth = system.planets.single { it.overworld }
		assertEquals("Earth", earth.name)
		assertEquals(PlanetClass.M, earth.planetClass)
		assertEquals("Moon", earth.moons.single().name)
		val home = galaxy.position(galaxy.home, 0.0)
		assertTrue(galaxy.near(home[0], home[1], home[2], 1.0).any { it.id == StarId.HOME })
	}

	@Test
	fun systemsHaveAVarietyOfWorlds() {
		val galaxy = small()
		val stars = galaxy.near(galaxy.radius * 0.35, 0.0, 0.0, 40.0)
		val systems = stars.map { galaxy.system(it) }
		val bodies = systems.flatMap { it.bodies }
		val classes = bodies.groupingBy { it.planetClass.letter }.eachCount().toSortedMap()
		println("${systems.size} systems, ${bodies.size} bodies; classes $classes; belts ${systems.sumOf { it.belts.size }}")
		assertTrue(classes.size >= 5, "classes $classes")
		assertTrue(bodies.any { it.planetClass == PlanetClass.M || it.planetClass == PlanetClass.O || it.planetClass == PlanetClass.L })
		// (The same system again: generated the same.)
		val again = Galaxy(galaxy.parameters).system(stars.first())
		assertEquals(systems.first().bodies.map { it.name to it.mass }, again.bodies.map { it.name to it.mass })
	}

	@Test
	fun wormholesAreFoundFromBothEnds() {
		val galaxy = small()
		// (Every link cell of the galaxy.)
		val cell = galaxy.sectorSize * Wormholes.CELL_SECTORS
		val n = ceil(1.6 * galaxy.radius / cell).toInt()
		val links = (-n until n).flatMap { x -> (-1..0).flatMap { y -> (-n until n).mapNotNull { z -> galaxy.wormholes.link(x, y, z) } } }
		println("${links.size} wormholes, cells of ${"%.1f".format(cell)} ly")
		assertTrue(links.isNotEmpty())
		for (link in links) {
			for (end in listOf(link.a, link.b)) {
				val star = assertNotNull(galaxy.star(end))
				assertTrue(galaxy.wormholes.of(star).any { it.id == link.id }, "link ${link.id} not found from ${StarId.format(end)}")
			}
		}
	}

	@Test
	fun samplesFollowTheStars() {
		// (A shape's samples against the generated stars: the share within half the radius, and within a thin slab.)
		for (preset in listOf("milky_way", "elliptical", "ring", "irregular")) {
			val galaxy = small(preset)
			val s = galaxy.sectorSize
			val n = ceil(1.6 * galaxy.radius / s).toInt()
			val ny = ceil((if (preset == "elliptical") 1.2 else 0.4) * galaxy.radius / s).toInt()
			var all = 0
			var inner = 0
			for (x in -n until n) for (y in -ny until ny) for (z in -n until n) for (star in galaxy.sector(x, y, z)) {
				all++
				if (star.guidingRadius < 0.5 * galaxy.radius) inner++
			}
			val random = SeededRandom(5)
			val out = DoubleArray(4)
			var sampledInner = 0
			val count = 40_000
			repeat(count) {
				galaxy.shape.sample(random, out)
				if (sqrt(out[0] * out[0] + out[2] * out[2]) < 0.5) sampledInner++
			}
			val stars = inner.toDouble() / all
			val sampled = sampledInner.toDouble() / count
			println("$preset: within half the radius: stars ${"%.3f".format(stars)}, samples ${"%.3f".format(sampled)}")
			assertTrue(abs(stars - sampled) < 0.04, "$preset: stars $stars, samples $sampled")
		}
	}

	@Test
	fun designationsAreUniqueAndReversible() {
		for (stars in listOf(1e4, GalaxyPresets.MILKY_WAY_STARS)) {
			val galaxy = Galaxy(GalaxyParameters(3L, GalaxyPresets.MILKY_WAY, stars = stars))
			val d = galaxy.designation
			val random = SeededRandom(8)
			val range = (2.0 * galaxy.radius / galaxy.sectorSize).toInt()
			repeat(10_000) {
				val id = StarId.of(random.nextInt(2 * range + 1) - range, random.nextInt(2 * range + 1) - range, random.nextInt(2 * range + 1) - range, random.nextInt(256))
				val text = d.of(id)
				assertEquals(id, d.parse(text), "$text")
				assertEquals(id, d.parse(text.lowercase().replace("-", "")), "$text, plain")
			}
			// (Out of range, written in full.)
			val far = StarId.of(32000, -32000, 31000, 300)
			assertTrue(d.of(far).startsWith("U"))
			assertEquals(far, d.parse(d.of(far)))
			assertEquals(StarId.HOME, d.parse(d.of(StarId.HOME)))
			// (Real stars: full names all different, each found again from its name.)
			val home = galaxy.position(galaxy.home, 0.0)
			val near = galaxy.near(home[0], home[1], home[2], if (stars > 1e6) 15.0 else 60.0)
			val names = near.map { galaxy.fullName(it) }
			assertEquals(names.size, names.toSet().size, "full names repeat")
			for (star in near.take(200)) assertEquals(star.id, galaxy.lookup(galaxy.fullName(star))?.id)
			println("%.0e stars: designations like ${d.of(near.first { it.id != StarId.HOME }.id)} (${d.axisBits} bits an axis); ${near.size} stars near home, e.g. ${names.take(3)}".format(stars))
		}
	}

	@Test
	fun everyPresetBuilds() {
		for (preset in GalaxyPresets.ALL) {
			val galaxy = Galaxy(GalaxyParameters(9L, preset, stars = 1e5))
			assertTrue(galaxy.density(0.0, 0.0, 0.0) > 0.0 || preset.id == "ring", preset.id)
			galaxy.near(galaxy.radius * 0.5, 0.0, 0.0, 5.0)
		}
	}
}
