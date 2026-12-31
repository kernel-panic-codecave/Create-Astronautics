package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.DeathSort
import net.kernelpanicsoft.astronautics.physics.galaxy.Deaths
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.Fate
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.physics.galaxy.Wreck
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.pow
import kotlin.math.sqrt

/** Stars' deaths (docs/space.md, Stars' lives): the calendar, and what a star is before and after. */
class DeathsTest {
	private fun galaxy(stars: Double = 1e6, every: Double = 120.0) = Galaxy(GalaxyParameters(42L, stars = stars, deathsEvery = every))

	private fun away(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]).pow(2) })

	@Test
	fun theCalendar() {
		val galaxy = galaxy()
		val start = System.nanoTime()
		val deaths = galaxy.deaths
		println("${deaths.all.size} deaths in ${(System.nanoTime() - start) / 1_000_000} ms: ${deaths.all.groupingBy { "${it.sort} ${if (it.years > 0) "to come" else "past"}" }.eachCount()}")
		val home = galaxy.position(galaxy.home, 0.0)
		println("The nearest to Earth: ${deaths.all.sortedBy { away(it.place, home) }.take(12).map { "%s %.0f ly, %.0f years, %.0f ly across".format(it.sort, away(it.place, home), it.years, 2.0 * it.reach(-it.years)) }}")
		val blasts = deaths.all.filter { it.sort !== DeathSort.SHED }
		assertTrue(blasts.size in 480..500, "${blasts.size}")
		assertTrue(blasts.count { it.years < 0 } in 235..255)
		assertTrue(blasts.count { it.sort === DeathSort.BURST } in 95..155)
		assertTrue(blasts.all { away(it.place, home) >= Deaths.AWAY - 2.0 * galaxy.cellSize })
		// (Where stars are born, the heavy ones.)
		fun births(p: DoubleArray) = galaxy.shape.births(p[0] / galaxy.radius, p[1] / galaxy.radius, p[2] / galaxy.radius)
		val (heavy, others) = deaths.all.partition { it.sort === DeathSort.COLLAPSE }
		assertTrue(heavy.map { births(it.place) }.average() > 1.5 * others.map { births(it.place) }.average())
		// (The same again; none in a galaxy without.)
		assertEquals(deaths.all.map { it.star to it.years }, galaxy().deaths.all.map { it.star to it.years })
		assertTrue(galaxy(every = 0.0).deaths.all.isEmpty())
	}

	@Test
	fun starsDieOnTheirDay() {
		val galaxy = galaxy()
		for (sort in listOf(DeathSort.COLLAPSE, DeathSort.BURST)) {
			val death = galaxy.deaths.all.first { it.years > galaxy.years && it.sort === sort }
			val before = galaxy.star(death.star)!!
			val name = galaxy.fullName(before)
			assertTrue(before.kind.ending || before.companions.singleOrNull()?.kind?.ending == true, "${before.kind.id} before")
			galaxy.system(before)
			assertTrue(death in galaxy.advance(death.years + 1.0))
			val after = galaxy.star(death.star)!!
			assertEquals(name, galaxy.fullName(after))
			assertEquals(galaxy.position(before, 0.0).toList(), galaxy.position(after, 0.0).toList())
			if (sort === DeathSort.BURST) {
				assertTrue(after.companions.isEmpty() && galaxy.system(after).planets.isEmpty())
			} else assertTrue(after.kind === StellarKind.NEUTRON_STAR || after.kind === StellarKind.BLACK_HOLE)
			assertTrue(galaxy.advance(death.years).isEmpty())
		}
		// (Those past are what's left, from the start.)
		for (death in galaxy.deaths.all.filter { it.years < 0.0 }) {
			val star = assertNotNull(galaxy.star(death.star)).let { galaxy.star(death.star)!! }
			if (death.sort === DeathSort.SHED) assertEquals(StellarKind.WHITE_DWARF, star.kind)
			if (death.sort === DeathSort.COLLAPSE) assertTrue(star.kind.remnant)
		}
	}

	@Test
	fun cloudsSpreadEverSlower() {
		val death = galaxy().deaths.all.first { it.sort === DeathSort.COLLAPSE }
		assertEquals(7.4, death.reach(30_000.0) / death.reach(200.0), 0.1)
		assertTrue(death.reach(30_000.0) in 2.0..6.0, "${death.reach(30_000.0)} ly")
		val steps = (0..300).map { death.reach(it * 100.0) }
		assertTrue(steps.zipWithNext().all { (a, b) -> b > a && b - a < 2.1 })
		// (Up in days, down in months.)
		assertTrue(death.glare(0.2) > 4.0e8 && death.glare(0.5) < 5.0e7 && death.glare(3.0) < 1.0e5 && death.glare(-1.0) == 0.0)
	}

	@Test
	fun whatItDoesToItsPlanets() {
		val galaxy = galaxy()
		val toCome = galaxy.deaths.all.filter { it.years > 0.0 }
		val planets = toCome.associateWith { galaxy.system(galaxy.star(it.star)!!).planets }
		println("Of ${toCome.size} stars to die ${planets.values.count { it.isNotEmpty() }} have planets: ${planets.values.flatten().size}, ${planets.values.flatten().groupingBy { if (it.build.giant) "giant" else Wreck.near(it.orbit.a).name }.eachCount()}")
		val seen = HashSet<Fate>()
		for ((death, before) in planets) {
			if (before.isEmpty()) continue
			val scale = PlayScale(trueLayout = true)
			val was = PlaySystem(galaxy.system(galaxy.star(death.star)!!), scale)
			galaxy.loose(death.star, LOOSED)
			val wreck = galaxy.wreck(death.star)!!
			assertEquals(before.size, wreck.struck.size)
			// (34 seconds an AU among its planets.)
			for (struck in wreck.struck) if (struck.body.orbit.a < 100.0) assertEquals(34.0 * struck.body.orbit.a, (struck.years - death.years) * 1200.0, 1.0)
			galaxy.advance(death.years + 1e-6)
			val just = galaxy.system(galaxy.star(death.star)!!)
			assertEquals(before.map { it.path }, just.planets.map { it.path })
			// (Let go, they go straight on, from where they were as fast as they went.)
			val now = PlaySystem(just, scale)
			for (body in now.bodies.filter { it.star < 0 && it.parent!!.star == 0 }) {
				val old = was.body(body.path)!!
				val a = DoubleArray(3); val b = DoubleArray(3); val v = DoubleArray(3); val c = DoubleArray(3)
				was.position(old, LOOSED, a); now.position(body, LOOSED + 1e-6, b); now.velocity(body, LOOSED + 5.0, v); now.position(body, LOOSED + 1000.0, c)
				for (k in 0..2) { assertEquals(a[k], b[k], 1e-3 * body.orbit!!.a); assertEquals(b[k] + 1000.0 * v[k], c[k], 1e-6 * body.orbit!!.a) }
			}
			for (struck in wreck.struck) {
				galaxy.advance(struck.years + 1e-9)
				val system = galaxy.system(galaxy.star(death.star)!!)
				seen += struck.fate
				assertTrue(struck.body.build.giant || system.planets.none { it.path == struck.body.path })
				when (struck.fate) {
					Fate.BROKEN -> assertTrue(system.belts.any { it.name == "${struck.body.name} debris" })
					Fate.MOLTEN -> assertEquals("E", system.body("${struck.body.path}w")!!.planetClass.letter)
					Fate.SCORCHED -> assertEquals("D", system.body("${struck.body.path}w")!!.planetClass.letter)
					Fate.STRIPPED -> assertTrue(system.body(struck.body.path)!!.mass < struck.body.mass)
				}
				for ((_, after) in struck.worlds) if (after != null) assertNotNull(system.body(after), after)
			}
		}
		assertTrue(Fate.MOLTEN in seen && Fate.SCORCHED in seen, "$seen")
	}

	private companion object {
		const val LOOSED = 5000.0
	}
}
