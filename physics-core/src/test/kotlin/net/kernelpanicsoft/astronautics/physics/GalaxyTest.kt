package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyVolume
import net.kernelpanicsoft.astronautics.physics.galaxy.SpiralArms
import java.util.concurrent.Callable
import java.util.concurrent.ForkJoinPool
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.ComponentKinds
import net.kernelpanicsoft.astronautics.physics.galaxy.DesignComponent
import net.kernelpanicsoft.astronautics.physics.galaxy.BeltFields
import net.kernelpanicsoft.astronautics.physics.galaxy.DebrisField
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyDesign
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.KeplerOrbit
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayScale
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.RingRocks
import net.kernelpanicsoft.astronautics.physics.galaxy.Rings
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClasses
import net.kernelpanicsoft.astronautics.physics.galaxy.BodyBuild
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.Stellar
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.kernelpanicsoft.astronautics.physics.galaxy.Wormholes

class GalaxyTest {

	/** How many stars a small galaxy of [preset] has, [all] of them and those within half its radius ([inner]). */
	private class Count(val all: Int, val inner: Int)

	private fun count(preset: String): Count = COUNTS.getValue(preset).value

	@Test
	fun theSameSeedMakesTheSameStars() {
		val a = small().cell(3, 0, -2)
		val b = small().cell(3, 0, -2)
		assertEquals(a.size, b.size)
		for (i in a.indices) {
			assertEquals(a[i].id, b[i].id)
			assertEquals(a[i].mass, b[i].mass)
			assertEquals(a[i].guidingRadius, b[i].guidingRadius)
		}
		assertTrue(small(seed = 7L).cell(3, 0, -2).map { it.mass } != a.map { it.mass } || a.isEmpty())
	}

	@Test
	fun aGalaxyHasAboutItsStars() {
		for (preset in listOf("milky_way", "elliptical", "ring", "irregular")) {
			val galaxy = small(preset)
			val count = count(preset).all
			println("$preset: ${count} stars of 10000, cell ${"%.2f".format(galaxy.cellSize)} ly, radius ${"%.1f".format(galaxy.radius)} ly")
			assertTrue(abs(count - 1e4) < 1e3, "$preset: $count stars, wanted about 10000")
		}
	}

	@Test
	fun theMilkyWayScaleIsLazy() {
		// (A Milky Way: only the cells near a place are made.)
		val galaxy = Galaxy(GalaxyParameters(1L, GalaxyPresets.MILKY_WAY, stars = GalaxyPresets.MILKY_WAY_STARS))
		val home = galaxy.position(galaxy.home, 0.0)
		val near = galaxy.near(home[0], home[1], home[2], 20.0)
		println("Milky Way: radius ${galaxy.radius} ly, cell ${"%.2f".format(galaxy.cellSize)} ly; ${near.size} stars within 20 ly of home")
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
		assertEquals(-123, StarId.cellX(id))
		assertEquals(45, StarId.cellY(id))
		assertEquals(32767, StarId.cellZ(id))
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
		// (A hell world of our own, inside Mercury's orbit; the real planets keep their paths.)
		val vulkan = system.planets.single { it.name == "Vulkan" }
		assertEquals(PlanetClass.Y, vulkan.planetClass)
		assertEquals("0", vulkan.path)
		assertTrue(vulkan.orbit.a < system.planets.single { it.name == "Mercury" }.orbit.a)
		val home = galaxy.position(galaxy.home, 0.0)
		assertTrue(galaxy.near(home[0], home[1], home[2], 1.0).any { it.id == StarId.HOME })
	}

	/** A world's as warm for its class as its star has it: nearer in, warmer; Earth neither; and class M's come both ways. */
	@Test
	fun worldsAreWarmedByTheirStar() {
		val m = PlanetClass.M
		val out = listOf(0.88, 0.95, 1.0, 1.1, 1.3, 1.43).map { m.warmth(1.0, PlanetClass.equilibrium(1.0, it)) }
		assertTrue(out.zipWithNext().all { (near, far) -> near > far }, "nearer is warmer: $out")
		assertEquals(0.0, out[2], 0.01)
		assertTrue(out.first() > 0.8 && out.last() < -0.8, "$out")
		assertEquals(0.0, PlanetClass.D.warmth(0.01, 100.0))
	}

	/** The game's own classes pick as the rules they were first written as did, for any body. */
	@Test
	fun classesAreFoundWhereTheyWere() {
		fun before(build: BodyBuild, mass: Double, temperature: Double, water: Double): PlanetClass {
			if (build.giant) return if (mass > 4000.0) PlanetClass.T else PlanetClass.J
			if (mass < 0.08) return PlanetClass.D
			val surface = temperature + 33.0 * minOf(mass, 4.0)
			return if (surface > 700.0) { if (mass > 1.5) PlanetClass.Y else PlanetClass.D }
			else if (surface > 400.0) { if (mass > 0.6 && water > 0.4) PlanetClass.N else PlanetClass.H }
			else if (surface > 330.0) PlanetClass.H
			else if (surface > 265.0) { if (water > 0.85) PlanetClass.O else if (water > 0.35) PlanetClass.M else PlanetClass.L }
			else if (surface > 220.0) { if (water > 0.5) PlanetClass.L else PlanetClass.K }
			else if (surface > 150.0) { if (water > 0.3) PlanetClass.P else PlanetClass.K }
			else PlanetClass.P
		}
		val random = SeededRandom(5L)
		val counts = HashMap<PlanetClass, Int>()
		repeat(200_000) {
			val build = listOf(BodyBuild.ROCKY, BodyBuild.ROCKY, BodyBuild.ROCKY, BodyBuild.DWARF, BodyBuild.GAS_GIANT)[random.nextInt(5)]
			val mass = 10.0.pow(if (build.giant) random.range(1.0, 4.0) else random.range(-3.0, 1.0)); val temperature = random.range(20.0, 1000.0); val water = random.nextDouble()
			val found = PlanetClasses.OWN.of(build, mass, temperature, water, random.nextLong())
			assertEquals(before(build, mass, temperature, water), found, "${build.id} of $mass at $temperature, $water wet")
			counts.merge(found, 1, Int::plus)
		}
		assertEquals(PlanetClass.ALL.count { it.found.isNotEmpty() }, counts.size, "every class found: $counts")
	}

	/** Another class where M's found shares its worlds by weight, or has them all by priority; nothing else changes, and the same galaxy comes out the same. */
	@Test
	fun classesCanBeAdded() {
		fun galaxy(vararg more: PlanetClass) = Galaxy(small().parameters, PlanetClasses(more.toList()))
		fun bodies(galaxy: Galaxy) = galaxy.near(galaxy.radius * 0.35, 0.0, 0.0, 60.0).flatMap { galaxy.system(it).bodies }
		fun other(weight: Double, priority: Int) = PlanetClass("test:x", "X", found = PlanetClass.M.found, weight = weight, priority = priority)
		val own = bodies(galaxy()); val shared = bodies(galaxy(other(3.0, 0))); val taken = bodies(galaxy(other(1.0, 1)))
		val earths = own.indices.filter { own[it].planetClass == PlanetClass.M }
		val share = earths.count { shared[it].planetClass.id == "test:x" } / earths.size.toDouble()
		println("${earths.size} class M worlds, $share of them another's of three times its weight")
		assertEquals(0.75, share, 0.15)
		assertTrue(earths.all { taken[it].planetClass.id == "test:x" }, "the higher priority has them all")
		assertTrue(own.indices.all { it in earths || own[it].planetClass == shared[it].planetClass && own[it].planetClass == taken[it].planetClass }, "the rest as they were")
		assertEquals(own.map { it.mass }, shared.map { it.mass })
		assertEquals(shared.map { it.planetClass }, bodies(galaxy(other(3.0, 0))).map { it.planetClass })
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

	/** Each end of a wormhole's on an orbit inside its system, clear of every planet's reach for ten of the longest's years. */
	@Test
	fun wormholesMouthsKeepClearOfPlanets() {
		val galaxy = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = 1e6))
		val home = galaxy.position(galaxy.home, 0.0)
		val ends = galaxy.wormholes.near(home[0], home[1], home[2], 300.0).take(40)
		assertTrue(ends.size > 5, "only ${ends.size} ends within 300 ly")
		val scale = PlayScale(trueLayout = true)
		val m = DoubleArray(3)
		val p = DoubleArray(3)
		for ((link, star) in ends) {
			val play = PlaySystem(galaxy.system(star), scale)
			val orbit = link.orbit(play, star.id)
			val span = 10.0 * play.bodies.mapNotNull { it.orbit?.period }.ifEmpty { listOf(orbit.period) }.max()
			for (k in 0 until 400) {
				val t = span * k / 400.0
				orbit.at(t, m, null)
				val r = sqrt(m.sumOf { it * it })
				assertTrue(r < play.boundary, "a mouth at $r, past ${play.boundary}")
				for (body in play.bodies) {
					if (body.star >= 0 || body.parent !== play.stars[0]) continue
					play.position(body, t, p)
					val d = sqrt((0..2).sumOf { (p[it] - m[it]) * (p[it] - m[it]) })
					assertTrue(d > body.reach, "${galaxy.fullName(star)}: a mouth $d from ${body.name}, its reach ${body.reach}")
				}
			}
		}
	}

	/** Rocks round a mouth: the same again from its seed, clear of the mouth and of one another; each one piece, within its reach. */
	@Test
	fun wormholesMouthsHaveDebris() {
		val galaxy = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = 1e6))
		val home = galaxy.position(galaxy.home, 0.0)
		val ends = galaxy.wormholes.near(home[0], home[1], home[2], 300.0).take(6)
		val scale = PlayScale(trueLayout = true)
		fun fields() = ends.map { (link, star) -> link.debris(PlaySystem(galaxy.system(star), scale), star, 2.5 * link.throat) to 2.5 * link.throat } +
			(galaxy.wormholes.toTheEnd.debris(PlaySystem(galaxy.system(galaxy.home), scale), galaxy.home, 120.0) to 120.0) + (galaxy.wormholes.debrisInTheEnd(120.0) to 120.0)
		val fields = fields()
		assertEquals(fields.flatMap { it.first.rocks.map { rock -> rock.seed to rock.at.toList() } }, fields().flatMap { it.first.rocks.map { rock -> rock.seed to rock.at.toList() } })
		assertTrue(fields[fields.size - 2].first.icy, "no ice past Neptune")
		for ((field, mouth) in fields) {
			assertTrue(field.rocks.size in 40..400, "${field.rocks.size} rocks")
			var biggest = 0
			for (rock in field.rocks) {
				val out = sqrt(rock.at.sumOf { it * it })
				assertTrue(out - rock.reach > 1.2 * mouth, "a rock $out from the middle of a mouth of $mouth")
				for (other in field.rocks) if (other !== rock)
					assertTrue(sqrt((0..2).sumOf { (rock.at[it] - other.at[it]).let { d -> d * d } }) > rock.radius + other.radius, "two rocks in one")
				var count = 0
				rock.blocks { x, y, z, material ->
					count++
					assertTrue(maxOf(abs(x), abs(y), abs(z)) <= rock.reach, "a block past its reach")
					assertTrue(material != DebrisField.NONE)
				}
				assertTrue(count > 0)
				biggest = maxOf(biggest, count)
			}
			println("debris round a mouth of $mouth: ${field.rocks.size} rocks, the biggest of $biggest blocks, icy ${field.icy}")
		}
	}

	/** A belt's fields: on orbits inside it, found near a place at any time just as looking at every one finds them, and each a heap of rocks clear of one another. */
	@Test
	fun beltsAreFieldsOfRocks() {
		val galaxy = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = 1e4))
		// (As the game lays it out: 250,000 blocks to one, Earth 1.25 million in radius.)
		val earth = 1.25e6 / 250_000.0
		val play = PlaySystem(galaxy.system(galaxy.home), PlayScale(blocksPerAu = 23_481.0 * earth, earthGlobe = earth, surfaceGravity = 9.81 / 250_000.0, helio = 3.8, trueLayout = true, grid = 250_000.0))
		val belt = BeltFields(play, 0)
		val r = DoubleArray(3)
		for (t in listOf(0.0, 1.0e5, 3.7e8)) {
			val id = 123_456L
			belt.orbit(id).at(t, r, null)
			val out = sqrt(r.sumOf { it * it })
			assertTrue(out in belt.inner * 0.97..belt.outer * 1.03, "a field $out out")
			val reach = 0.01 * out
			val near = belt.near(r, reach, t)
			assertEquals(id, near.first().first)
			assertTrue(near.first().second < 1e-6 * out, "${near.first().second} from itself")
			val p = DoubleArray(3)
			val all = (0L until BeltFields.LANES.toLong() * BeltFields.SLOTS).filter { each ->
				belt.has(each) && run { belt.orbit(each).at(t, p, null); sqrt((0..2).sumOf { (p[it] - r[it]) * (p[it] - r[it]) }) < reach }
			}
			println("belt at $t: ${near.size} fields within a hundredth of the way to the star, the nearest other ${near[1].second / out}")
			assertEquals(all.toSet(), near.map { it.first }.toSet())
		}
		assertTrue((0 until BeltFields.LANES).all { belt.has(it * BeltFields.SLOTS.toLong()) }, "the asteroid belt's lanes swept")
		assertTrue((0 until BeltFields.LANES).count { BeltFields(play, 1).has(it * BeltFields.SLOTS.toLong()) } > BeltFields.LANES / 2, "the Kuiper belt's lanes swept")
		for (index in 0..1) assertTrue(BeltFields(play, index).nearest(DoubleArray(3), 5.0) != null, "nothing in belt $index")
		val field = belt.rocks(77L)
		assertEquals(field.rocks.map { it.seed to it.at.toList() }, belt.rocks(77L).rocks.map { it.seed to it.at.toList() })
		for (rock in field.rocks) {
			assertTrue(sqrt(rock.at.sumOf { it * it }) <= field.outer)
			for (other in field.rocks) if (other !== rock)
				assertTrue(sqrt((0..2).sumOf { (rock.at[it] - other.at[it]).let { d -> d * d } }) > rock.radius + other.radius, "two rocks in one")
		}
		val big = field.rocks.maxBy { it.radius }
		var blocks = 0
		big.blocks { _, _, _, _ -> blocks++ }
		println("a field ${field.outer} out: ${field.rocks.size} rocks, the biggest $blocks blocks, ${big.reach} reach; ${field.rocks.count { sqrt(it.at.sumOf { c -> c * c }) < 300.0 }} within 300 of its middle")
	}

	/** Rings: Saturn's bright, the other giants' faint, about one in three elsewhere bright; and their rocks, found near a place as looking at them all finds them, none ever meeting another. */
	@Test
	fun giantsHaveRings() {
		val galaxy = Galaxy(GalaxyParameters(11L, GalaxyPresets.MILKY_WAY, stars = 1e6))
		val home = galaxy.system(galaxy.home)
		for (path in listOf("5", "6", "7", "8")) {
			val rings = Rings.of(galaxy.home, home.body(path)!!)!!
			assertEquals(path == "6", rings.bright)
			assertTrue(abs(rings.pole.sumOf { it * it } - 1.0) < 1e-9)
			val v = doubleArrayOf(0.3, -0.5, 0.8)
			for (k in 0..2) assertEquals(v[k], rings.back(rings.own(v))[k], 1e-12)
		}
		assertTrue(home.bodies.filter { !it.build.giant }.all { Rings.of(galaxy.home, it) == null })
		val at = galaxy.position(galaxy.home, 0.0)
		val giants = galaxy.near(at[0], at[1], at[2], 60.0).filter { it.id != galaxy.home.id }.flatMap { star -> galaxy.system(star).planets.filter { it.build.giant }.map { star to it } }
		val bright = giants.count { (star, body) -> Rings.of(star, body)?.bright == true }
		println("rings: $bright bright of ${giants.size} giants, ${giants.count { (star, body) -> Rings.of(star, body) != null }} with any")
		assertTrue(bright.toDouble() / giants.size in 0.2..0.47)

		val rings = Rings.of(galaxy.home, home.body("6")!!)!!
		assertEquals(0.0, rings.depth(2.214))
		val radius = 1.18e7
		val rocks = RingRocks(rings, radius, 9.81 * 1.25e6 * 1.25e6 * 95.2)
		val out = 1.75 * radius
		for (t in listOf(0.0, 1234.5, 2.0e6)) {
			val near = rocks.near(out, 1.0, 0.0, 600.0, t)
			val places = near.associate { it.index to rocks.at(it, t) }
			val here = rocks.at(out, 1.0, 0.0)
			fun apart(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
			println("rings at $t: ${near.size} rocks within 600, ${near.maxOf { it.rock.radius }} the biggest")
			assertTrue(near.size in 60..400, "${near.size} rocks")
			// (Nearer, found from there and from farther alike.)
			assertEquals(places.filter { apart(it.value, here) < 300.0 }.keys, rocks.near(out, 1.0, 0.0, 300.0, t).filter { apart(rocks.at(it, t), here) < 300.0 }.map { it.index }.toSet())
			for (a in near) {
				assertTrue(rocks.rock(a.index)!!.rock.seed == a.rock.seed)
				for (b in near) if (a.index < b.index) assertTrue(apart(places[a.index]!!, places[b.index]!!) > a.rock.radius + b.rock.radius, "two rocks in one")
			}
		}
		val slide = rocks.rate(out) * out - rocks.rate(out + RingRocks.LANE) * (out + RingRocks.LANE)
		println("lanes slide by at $slide blocks a second, going ${rocks.rate(out) * out}")
	}

	/** Tears by many seeds: within their reach, as wide one way as another and wide enough for a big ship, their branches out every way, crossed inside the edge alone. */
	@Test
	fun riftsAreTears() {
		val narrow = (0L until 2000L).associateWith { Rift(it, 120.0).clearance(0.0, 0.0, 0.0) }.filterValues { it < 36.0 - 1e-9 }
		assertTrue(narrow.isEmpty(), "too narrow in their middles: $narrow")
		for (seed in 0L until 200L) {
			val rift = Rift(seed, 120.0)
			val ends = rift.pieces.flatMap { listOf(it.a, it.b) }
			assertEquals(ends.map { it.toList() }, Rift(seed, 120.0).pieces.flatMap { listOf(it.a.toList(), it.b.toList()) })
			assertEquals(120.0, ends.maxOf { p -> sqrt(p.sumOf { it * it }) }, 1e-6)
			assertTrue(rift.pieces.size in 60..520, "${rift.pieces.size} pieces")
			// (Out every way, not in one plane.)
			for (way in 0 until 4) {
				val x = cos(way * PI / 4.0)
				val z = sin(way * PI / 4.0)
				assertTrue(ends.maxOf { it[0] * x + it[2] * z } > 30.0 && ends.minOf { it[0] * x + it[2] * z } < -30.0, "no branches one way, seed $seed")
			}
			// (Its ball, on the way out from its middle: past a face for good, or into a branch.)
			val round = SeededRandom(seed + 5L)
			val out = List(60) {
				val way = DoubleArray(3) { round.gaussian() }.let { v -> sqrt(v.sumOf { it * it }).let { l -> DoubleArray(3) { v[it] / l } } }
				generateSequence(30.0) { it + 1.0 }.first { rift.clearance(DoubleArray(3) { k -> way[k] * it }) < 0.0 }
			}.sorted()
			assertTrue(out.first() > 30.0 && out.first() > 0.6 * out[30], "${out.first()} to its face one way, ${out[30]} most, seed $seed")
			val axes = listOf(rift.across, rift.up, rift.normal)
			for (a in axes) for (b in axes) assertEquals(if (a === b) 1.0 else 0.0, (0..2).sumOf { a[it] * b[it] }, 1e-12)
			val some = SeededRandom(seed)
			val q = DoubleArray(3)
			repeat(20) {
				val at = DoubleArray(3) { some.range(-130.0, 130.0) }
				val near = rift.around(at[0], at[1], at[2], 4.0)
				repeat(5) {
					val p = DoubleArray(3) { at[it] + some.range(-2.3, 2.3) }
					assertEquals(rift.clearance(p), rift.clearance(p[0], p[1], p[2], near, q), 1e-9)
				}
			}
			// (Gone into from any side, never out of.)
			for (way in 0 until 8) {
				val from = doubleArrayOf(300.0 * cos(way * PI / 4.0), 0.0, 300.0 * sin(way * PI / 4.0))
				val hit = rift.entered(from, DoubleArray(3))
				assertTrue(hit != null && rift.clearance(hit) in 0.0..0.5, "not gone into, seed $seed")
				assertTrue(rift.entered(DoubleArray(3), from) == null, "gone into on the way out, seed $seed")
			}
			assertTrue(rift.entered(doubleArrayOf(125.0, 0.0, 125.0), doubleArrayOf(125.0, 0.0, -125.0)) == null, "gone into past its reach")
		}
	}

	/** The home system's wormhole to the End: there in every galaxy, past the last planet's reach and inside the system; its other mouth out by the End's outer islands, clear over them. */
	@Test
	fun homeHasAWormholeToTheEnd() {
		for (seed in 1L..20L) {
			val galaxy = Galaxy(GalaxyParameters(seed, GalaxyPresets.MILKY_WAY, stars = 1e4))
			val link = galaxy.system(galaxy.home).wormholes.single()
			assertEquals(StarId.END, link.other(StarId.HOME))
			val play = PlaySystem(galaxy.system(galaxy.home), PlayScale(trueLayout = true))
			val r = DoubleArray(3)
			val orbit = link.orbit(play, StarId.HOME)
			val last = play.bodies.filter { it.star < 0 && it.parent === play.stars[0] }.maxOf { it.orbit!!.a * (1.0 + it.orbit!!.e) + it.reach }
			for (k in 0 until 100) {
				orbit.at(orbit.period * k / 100.0, r, null)
				val d = sqrt(r.sumOf { it * it })
				assertTrue(d > 1.1 * last && d < play.boundary, "at $d: the last planet to $last, the edge at ${play.boundary}")
			}
			val at = galaxy.wormholes.endPlace
			val across = sqrt(at[0] * at[0] + at[2] * at[2])
			val mouth = 2.5 * link.throat
			assertTrue(across > 1000.0 && at[1] - mouth > 100.0, "at $across, $mouth across")
		}
	}

	@Test
	fun wormholesAreFoundFromBothEnds() {
		val galaxy = small()
		// (Every link sector of the galaxy.)
		val sector = galaxy.cellSize * Wormholes.SECTOR_CELLS
		val n = ceil(1.6 * galaxy.radius / sector).toInt()
		val links = (-n until n).flatMap { x -> (-1..0).flatMap { y -> (-n until n).mapNotNull { z -> galaxy.wormholes.link(x, y, z) } } }
		println("${links.size} wormholes, sectors of ${"%.1f".format(sector)} ly")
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
			val found = count(preset)
			val random = SeededRandom(5)
			val out = DoubleArray(4)
			var sampledInner = 0
			val count = 40_000
			repeat(count) {
				galaxy.shape.sample(random, out)
				if (sqrt(out[0] * out[0] + out[2] * out[2]) < 0.5) sampledInner++
			}
			val stars = found.inner.toDouble() / found.all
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
			val range = (2.0 * galaxy.radius / galaxy.cellSize).toInt()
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
	fun sectorsAndStarsHaveUniqueNamesThatReadBack() {
		for (stars in listOf(1e4, GalaxyPresets.MILKY_WAY_STARS)) {
			val galaxy = Galaxy(GalaxyParameters(4L, GalaxyPresets.MILKY_WAY, stars = stars))
			val sectors = galaxy.sectors
			// (Sector names: distinct over a block of sectors, each read back to its place.)
			val names = HashMap<String, List<Int>>()
			for (x in -6..6) for (y in -2..2) for (z in -6..6) {
				val name = sectors.name(x, y, z)
				assertTrue(names.put(name.lowercase(), listOf(x, y, z)) == null, "sector name $name repeats")
				assertEquals(listOf(x, y, z), sectors.parse(name)?.toList(), "sector $name")
			}
			// (Star names: distinct in a sector, each found again from its full name.)
			val home = galaxy.position(galaxy.home, 0.0)
			val near = galaxy.near(home[0], home[1], home[2], if (stars > 1e6) 20.0 else 80.0).filter { it.id != StarId.HOME }
			for ((sector, members) in near.groupBy { sectors.of(it.id).toList() }) {
				val own = members.map { sectors.starName(it.id) }
				assertEquals(own.size, own.toSet().size, "star names repeat in sector $sector")
			}
			for (star in near) {
				val name = galaxy.fullName(star)
				assertEquals(star.id, galaxy.lookup(name)?.id, "full name $name")
				assertEquals(star.id, galaxy.lookup(name.lowercase())?.id, "full name $name, lower case")
			}
			println("%.0e stars: sectors of %.0f ly, e.g. ${names.keys.take(3)}; stars e.g. ${near.take(3).map { galaxy.fullName(it) }}".format(stars, sectors.size))
		}
	}

	@Test
	fun manyStarsAreMultiple() {
		val galaxy = small()
		val stars = galaxy.near(galaxy.radius * 0.35, 0.0, 0.0, 60.0)
		val byCount = stars.groupingBy { it.multiplicity }.eachCount().toSortedMap()
		val multiple = stars.count { it.multiplicity > 1 }.toDouble() / stars.size
		println("multiplicity $byCount (${"%.2f".format(multiple)} multiple)")
		assertTrue(multiple in 0.2..0.5, "multiple fraction $multiple")
		assertTrue((byCount[3] ?: 0) > 0, "no triples")
		for (star in stars) for (c in star.companions) assertTrue(c.initialMass <= star.initialMass + 1e-9, "a companion heavier than its primary")
		// (Planets stay where they'd be stable: out from close pairs, in from wide companions.)
		for (star in stars.filter { it.multiplicity > 1 }) {
			val system = galaxy.system(star)
			val nearest = star.companions.first().orbit
			for (planet in system.planets) {
				if (nearest.a < 2.0) assertTrue(planet.orbit.a >= 3.0 * nearest.a, "a planet inside a close pair's orbit")
				else assertTrue(planet.orbit.a <= 0.25 * nearest.a * (1.0 - nearest.e) * 2.1, "a planet out past a wide companion's reach")
			}
			assertEquals(star.multiplicity, system.starNames.size)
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

	/** The light an eye gets used to ([GalaxyVolume.light]): much more by the core than half way out, less with thicker dust, none far off. */
	@Test
	fun lightAllRound() {
		val shape = GalaxyPresets.MILKY_WAY.shape(42L)
		val core = GalaxyVolume.light(shape, doubleArrayOf(0.001, 0.0, 0.0), 0.25)
		val out = GalaxyVolume.light(shape, doubleArrayOf(0.5, 0.0, 0.0), 0.25)
		assertTrue(core > 5.0 * out && out > 0.0, "$core by the core, $out half way out")
		assertTrue(GalaxyVolume.light(shape, doubleArrayOf(0.5, 0.0, 0.0), 2.0) < out)
		assertTrue(GalaxyVolume.light(shape, doubleArrayOf(0.0, 50.0, 0.0), 0.25) < 1e-6)
	}

	/** Gas is where galaxies have it: in spirals' disks, thinner than their stars, down their arms' inner edges; none in ellipticals. Their picture for shaders (GalaxyVolume) has it where it is. */
	@Test
	fun gasLiesInLanes() {
		val milkyWay = GalaxyPresets.MILKY_WAY.shape(42L)
		val elliptical = GalaxyPresets.ELLIPTICAL.shape(42L)
		val random = SeededRandom(3L)
		var plane = 0.0; var above = 0.0; var stars = 0.0; var starsAbove = 0.0
		repeat(4000) {
			val rho = random.range(0.25, 0.8); val a = random.range(0.0, 2.0 * PI)
			val x = rho * cos(a); val z = rho * sin(a)
			assertEquals(0.0, elliptical.gas(x, 0.0, z))
			plane += milkyWay.gas(x, 0.0, z); above += milkyWay.gas(x, 0.01, z)
			stars += milkyWay.density(x, 0.0, z); starsAbove += milkyWay.density(x, 0.01, z)
			assertTrue(milkyWay.gas(x, 0.0, z) >= 0.0 && milkyWay.births(x, 0.0, z) in 0.0..1.0)
		}
		assertTrue(plane > 0.0 && above / plane < 0.5 * starsAbove / stars, "gas ${above / plane} as thick up there, stars ${starsAbove / stars}")
		// (Even arms: the lane's thickest inside the crest, where the arm's turn has yet to come round to.)
		val arms = SpiralArms(2, 0.28, 0.24, 0.8)
		for (rho in listOf(0.3, 0.45, 0.6)) {
			val around = (0 until 3600).map { it * PI / 3600 }
			val crest = around.maxBy { arms.modulation(rho, it) }
			val lane = around.maxBy { arms.lanes(rho, it) }
			assertTrue((lane - crest).mod(PI) in 0.1..0.4, "at $rho the lane's ${(lane - crest).mod(PI)} round from the crest")
		}
		// (The picture, at a texel in a lane.)
		val picture = GalaxyVolume.of(milkyWay)
		val k = GalaxyVolume.DEEP / 2
		val y = GalaxyVolume.height((k + 0.5) / GalaxyVolume.DEEP * 2.0 - 1.0)
		for ((i, j) in listOf(60 to 128, 170 to 90, 128 to 200)) {
			val x = GalaxyVolume.place((i + 0.5) / GalaxyVolume.WIDE * 2.0 - 1.0); val z = GalaxyVolume.place((j + 0.5) / GalaxyVolume.WIDE * 2.0 - 1.0)
			val at = ((k / GalaxyVolume.ACROSS * GalaxyVolume.WIDE + j) * GalaxyVolume.WIDTH + k % GalaxyVolume.ACROSS * GalaxyVolume.WIDE + i) * 4
			assertEquals(milkyWay.density(x, y, z), (picture[at] + picture[at + 1]).toDouble(), 1e-4 * milkyWay.density(x, y, z))
			assertEquals(milkyWay.gas(x, y, z), picture[at + 2].toDouble(), 1e-5 + 1e-4 * milkyWay.gas(x, y, z))
		}
		assertTrue(picture.all { it.isFinite() && it >= 0f })
		assertTrue(GalaxyVolume.grain().all { it in 0f..1f })
	}

	@Test
	fun designsRoundTripAsText() {
		// (Every preset, and a design of every kind with some numbers changed: the text reads back to the same density.)
		val own = GalaxyDesign(ComponentKinds.all.mapIndexed { i, kind ->
			var c = DesignComponent(kind, 0.1 + 0.1 * i, kind.values())
			for (p in kind.params.take(2)) c = c.with(p.id, p.min + 0.37 * (p.max - p.min))
			c
		})
		for (design in GalaxyPresets.ALL.map { it.design } + own) {
			val text = design.encode()
			val back = assertNotNull(GalaxyDesign.decode(text), text)
			assertEquals(text, back.encode())
			val a = design.shape(5L)
			val b = back.shape(5L)
			for (x in listOf(0.0, 0.1, 0.3, 0.6)) assertEquals(a.density(x, 0.0, 0.2 * x), b.density(x, 0.0, 0.2 * x), 1e-12 * (1.0 + a.density(x, 0.0, 0.2 * x)))
		}
		val custom = GalaxyPresets.of(GalaxyPresets.CUSTOM, own.encode())
		assertTrue(custom.custom)
		Galaxy(GalaxyParameters(2L, custom, stars = 1e5)).near(0.0, 0.0, 0.0, 50.0)
		assertEquals(GalaxyPresets.RING, GalaxyPresets.of("ring", null))
	}

	private companion object {
		fun small(preset: String = "milky_way", seed: Long = 42L) =
			Galaxy(GalaxyParameters(seed, GalaxyPresets.byId(preset)!!, stars = 1e4))

		/** Each preset's stars counted cell by cell over its whole box, a slice across at a time on every core: once, whichever tests ask. */
		val COUNTS = listOf("milky_way", "elliptical", "ring", "irregular").associateWith { preset ->
			lazy {
				val galaxy = small(preset)
				val s = galaxy.cellSize
				val n = ceil(1.6 * galaxy.radius / s).toInt()
				val ny = ceil((if (preset == "elliptical") 1.2 else 0.4) * galaxy.radius / s).toInt()
				// (In a pool of its own: in the tests', its threads would take up other tests while they wait, and those might wait for this.)
				val slices = ForkJoinPool().use { pool -> pool.submit(Callable { IntStream.range(-n, n).parallel().mapToObj { x ->
					var all = 0
					var inner = 0
					for (y in -ny until ny) for (z in -n until n) for (star in galaxy.cell(x, y, z)) {
						all++
						if (star.guidingRadius < 0.5 * galaxy.radius) inner++
					}
					Count(all, inner)
				}.toList() }).get() }
				Count(slices.sumOf { it.all }, slices.sumOf { it.inner })
			}
		}
	}

	/** What ores a world has: its class's by its own luck, the same each time asked; one no class knows of has luck alone; the overworld the usual. Wetter class M worlds have more coal, class K ones none. */
	@Test
	fun oresByClassAndLuck() {
		val galaxy = small()
		val earth = galaxy.system(galaxy.home).bodies.single { it.overworld }
		assertTrue(listOf("c:ores/coal", "c:ores/iron", "pack:odd_ore").all { earth.richness(galaxy.home.id, it) == 1.0 })
		fun world(planetClass: PlanetClass, n: Int, water: Double = 0.5) = Body("$n", "", BodyBuild.ROCKY, planetClass, 1.0, 1.0, earth.orbit, emptyList(), water = water)
		fun all(planetClass: PlanetClass, ore: String, water: Double = 0.5) = (1..4000).map { world(planetClass, it, water).richness(7L, ore) }
		assertTrue(all(PlanetClass.K, "c:ores/coal").all { it == 0.0 })
		val odd = all(PlanetClass.K, "pack:odd_ore").sorted(); val iron = all(PlanetClass.K, "c:ores/iron").sorted()
		assertTrue(abs(odd[2000] - 1.0) < 0.05 && odd[400] < 0.6 && odd[3600] > 1.7 && abs(iron[2000] - 2.0) < 0.1 && iron.last() <= Body.RICHEST, "unknown: ${odd[400]}, ${odd[2000]}, ${odd[3600]}; class K's iron ${iron[2000]}")
		// (Aresite's on Mars, not on Earth, and on about one world in twelve.)
		val home = galaxy.system(galaxy.home).bodies
		assertTrue(home.single { it.name == "Mars" }.richness(galaxy.home.id, Body.ARESITE) == 2.0 && earth.richness(galaxy.home.id, Body.ARESITE) == 0.0)
		val rare = all(PlanetClass.K, Body.ARESITE)
		assertTrue(rare.count { it > 0.0 } in 270..400 && rare.all { it == 0.0 || it in 1.0..2.0 }, "aresite on ${rare.count { it > 0.0 }} of 4000")
		val dry = all(PlanetClass.M, "c:ores/coal", 0.4).average(); val wet = all(PlanetClass.M, "c:ores/coal", 0.8).average()
		assertTrue(wet > 1.3 * dry, "coal on dry worlds $dry, on wet $wet")
		val lifts = (1..4000).map { world(PlanetClass.K, it).lift(7L, "c:ores/copper") }.sorted()
		assertTrue(earth.lift(galaxy.home.id, "c:ores/copper") == 0.0 && lifts.first() < -0.99 && lifts.last() < 1.0 && lifts.last() > 0.99 && abs(lifts[1000] + 0.5) < 0.05 && abs(lifts[3000] - 0.5) < 0.05, "copper's lifts ${lifts[0]}, ${lifts[1000]}, ${lifts[3000]}")
		assertTrue(world(PlanetClass.K, 3).richness(7L, "c:ores/iron") == world(PlanetClass.K, 3).richness(7L, "c:ores/iron"))
	}
}
