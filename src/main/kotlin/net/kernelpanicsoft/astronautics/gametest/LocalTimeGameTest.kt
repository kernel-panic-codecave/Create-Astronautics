package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SleepWarp
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/** Day and night by place (LocalTime, SpaceClock, SleepWarp; docs/space.md). One batch each: they all move the one clock. */
@Suppress("unused")
class LocalTimeGameTest {
	/** Mars's surface, made: it goes round, as a test world's overworld doesn't (a flat one keeps the game's day). */
	private fun GameTestHelper.mars(): ServerLevel {
		val galaxy = GalaxyWorld.of(level.server)
		return PlanetSurfaces.surface(level.server, galaxy.home.id, galaxy.system(galaxy.home).planets.single { it.name == "Mars" })!!
	}

	private fun gone(level: ServerLevel) = PlanetSurfaces.remove(level.server, level.dimension().location().path.substringAfter('/'))

	/**
	 * The Moon's phase is what it really is: on the Moon's own ground, Earth's in its sky, over a month of Earth's going round:
	 * full when it's opposite the Sun, new when it's before it, every phase in turn, and the brightness and what a dimension's type
	 * makes of the level's day time agree with it.
	 */
	@GameTest(template = SMALL, batch = "astronautics_moon_phase", timeoutTicks = 40)
	fun GameTestHelper.moonsPhaseIsTheSkys() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		val moon = play.bodies.single { it.name == "Moon" }
		val earth = moon.parent!!
		val ground = PlanetSurfaces.surface(server, galaxy.home.id, moon.body!!)!!
		val seen = ArrayList<Int>()
		fun at(body: PlayBody, t: Double) = DoubleArray(3).also { play.position(body, t, it) }.let { Vec3(it[0], it[1], it[2]) }
		var turned = 0.0
		var last = at(earth, SpaceClock.seconds(ground)).subtract(at(moon, SpaceClock.seconds(ground))).normalize()
		var days = 0.0
		while (turned < 2.2 * PI) {
			val t = SpaceClock.seconds(ground)
			val way = at(earth, t).subtract(at(moon, t)).normalize()
			turned += acos(way.dot(last).coerceIn(-1.0, 1.0)); last = way
			val apart = acos(way.dot(at(play.bodies[0], t).subtract(at(moon, t)).normalize()).coerceIn(-1.0, 1.0))
			val phase = ground.moonPhase
			// (How far from full, of 4, either side of it.)
			val from = minOf(phase, 8 - phase)
			// (Its phase goes by how far round it is, half of one off at most; its orbit's five degrees' tilt has it that much farther off the Sun's line.)
			assertTrue(abs(from - 4.0 * (1.0 - apart / PI)) <= 0.5 + 0.05, "phase $phase, but it's ${toDegrees(apart)} degrees from the Sun")
			assertTrue(ground.dimensionType().moonPhase(ground.dayTime) == phase, "a dimension's type has it another")
			assertTrue(ground.moonBrightness == DimensionType.MOON_BRIGHTNESS_PER_PHASE[phase], "its brightness is another's")
			if (seen.lastOrNull() != phase) seen += phase
			SpaceClock.skip(server, 20.0 * 1800.0); days += 1800.0
		}
		CreateAstronautics.LOGGER.info("Moon's phases: {} over {} hours", seen, days / 3600.0)
		assertTrue(seen.toSet().size == 8 && seen.zipWithNext().all { (a, b) -> b == (a + 1) % 8 }, "in turn: $seen")
		gone(ground)
		succeed()
	}

	/**
	 * Noon on one side of Mars's midnight on the other; the Sun overhead at the equator at noon and along the
	 * horizon at the pole; whatever's asking (a place entered) told its own; /time turns the planet to the hour asked.
	 */
	@GameTest(template = SMALL, batch = "astronautics_local_time", timeoutTicks = 40)
	fun GameTestHelper.oppositeSidesHaveOppositeHours() {
		val mars = mars()
		val shape = PlanetGravity.of(mars)!!.shape
		val x = shape.centreX + 1234.0
		val z = shape.centreZ.toDouble()
		assertTrue(LocalTime.has(mars), "Mars goes by its places' time")
		LocalTime.set(mars, x, z, 6000L)
		val noon = LocalTime.at(mars, x, z)!!
		val far = LocalTime.at(mars, x + shape.half, z)!!
		val east = LocalTime.at(mars, x + shape.side / 4.0, z)!!
		val pole = LocalTime.at(mars, x, z - shape.halfZ + 1.0)!!
		CreateAstronautics.LOGGER.info("Local time: noon {} (its Sun {}), across the planet {} ({}), a quarter east {} ({}), the pole's Sun {}",
			noon.clock, noon.angle, far.clock, far.angle, east.clock, east.angle, pole.angle)
		assertTrue(abs(noon.clock - 0.25) < 1e-3, "/time set noon has it noon there: ${noon.clock}")
		assertTrue(minOf(noon.angle, 1.0 - noon.angle) < 0.03, "the Sun's overhead at noon: ${noon.angle}")
		assertTrue(abs(far.clock - 0.75) < 1e-3 && abs(far.angle - 0.5) < 0.03, "midnight across the planet: ${far.clock}")
		assertTrue(abs(east.clock - 0.5) < 1e-3, "east's ahead: ${east.clock}")
		assertTrue(abs(minOf(pole.angle, 1.0 - pole.angle) - 0.25) < 0.03, "along the horizon at the pole: ${pole.angle}")
		fun <T> asking(at: Double, ask: () -> T): T {
			val before = LocalTime.enter(mars, at, 64.0, z)
			try {
				return ask()
			} finally {
				LocalTime.leave(before)
			}
		}
		assertTrue(asking(x) { mars.isDay && mars.getTimeOfDay(1f).let { minOf(it, 1f - it) } < 0.03f }, "day for one asking there")
		assertTrue(asking(x + shape.half) { mars.isNight && mars.skyDarken == 11 && mars.dayTime % 24000L in 17900L..18100L },
			"night for one asking across the planet: ${asking(x + shape.half) { mars.dayTime % 24000L }}")
		gone(mars)
		succeed()
	}

	/**
	 * The Moon keeps its map's middle to Earth, and Vulkan its to the Sun, all round their orbits (as far off as their
	 * orbits are stretched and tipped); Mercury turns three times in two years; Earth turns as it did.
	 */
	@GameTest(template = SMALL, batch = "astronautics_tidal_locking", timeoutTicks = 40)
	fun GameTestHelper.closeBodiesKeepOneFace() {
		val galaxy = GalaxyWorld.of(level.server)
		val play = SystemDimensions.play(galaxy.system(galaxy.home))
		fun body(name: String) = play.bodies.first { it.name == name }
		fun off(name: String): Double {
			val b = body(name)
			return (0 until 24).maxOf { n ->
				val t = b.orbit!!.period * n / 24.0
				val r = DoubleArray(3).also { b.orbit!!.position(t, it) }
				val face = DoubleArray(3).also { GlobeChart.wayAt(0.5, 0.5, SphereFrames.spin(play, b, t), it) }
				toDegrees(acos((-(0..2).sumOf { r[it] * face[it] } / sqrt(r.sumOf { it * it })).coerceIn(-1.0, 1.0)))
			}
		}
		val moon = off("Moon")
		val vulkan = off("Vulkan")
		val mercury = body("Mercury").let { it.orbit!!.period / SphereFrames.day(it) }
		CreateAstronautics.LOGGER.info("Tidal locking: the Moon's face at most {} degrees off Earth, Vulkan's {} off the Sun; Mercury {} turns a year; days (hours): {}", moon, vulkan, mercury,
			play.bodies.filter { it.orbit != null }.joinToString { "${it.name} ${"%.1f".format(SphereFrames.day(it) / 3600.0)}/${"%.1f".format(SphereFrames.solarDay(it) / 3600.0)}" })
		assertTrue(moon < 13.0, "the Moon keeps its face to Earth: $moon degrees off")
		assertTrue(vulkan < 9.0, "Vulkan keeps its face to the Sun: $vulkan degrees off")
		assertTrue(abs(mercury - 1.5) < 1e-6, "Mercury's three turns in two years: $mercury")
		assertTrue(body("Earth").body!!.locked == null && SphereFrames.day(body("Earth")) / 3600.0 in 8.0..10.0, "Earth's day as it was")
		assertTrue(SphereFrames.solarDay(body("Vulkan")).isInfinite(), "no day on Vulkan")
		succeed()
	}

	/** Two asleep on opposite sides: the clock runs to the morning of the one whose night it is and stops, evening for the other; then to theirs. */
	@GameTest(template = SMALL, batch = "astronautics_sleep_warp", timeoutTicks = 1600)
	fun GameTestHelper.sleepRunsToTheFirstMorning() {
		val mars = mars()
		val shape = PlanetGravity.of(mars)!!.shape
		val z = shape.centreZ.toDouble()
		val one = Vec3(shape.centreX.toDouble(), 64.0, z)
		val other = Vec3(shape.centreX.toDouble() + shape.half, 64.0, z)
		LocalTime.set(mars, one.x, z, 14000L)
		var sleeping = one
		var ticks = 0
		var fastest = 0.0
		var last = SpaceClock.now(level.server)
		onEachTick {
			val now = SpaceClock.now(level.server)
			assertTrue(now >= last, "the clock never goes back")
			last = now
			fastest = maxOf(fastest, SpaceClock.rate)
			if (LocalTime.at(mars, sleeping.x, z)!!.dark) {
				ticks++
				assertTrue(SleepWarp.toMorning(mars, listOf(sleeping)), "there's a morning to wait for")
				return@onEachTick
			}
			SleepWarp.stop(level.server)
			val here = LocalTime.at(mars, sleeping.x, z)!!
			val across = LocalTime.at(mars, if (sleeping === one) other.x else one.x, z)!!
			CreateAstronautics.LOGGER.info("Sleep warp: morning ({}) after {} ticks, at most {} times as fast; across the planet {}", here.clock, ticks, fastest, across.clock)
			assertTrue(here.clock < 0.03, "stopped at the morning, not past it: ${here.clock}")
			assertTrue(across.clock in 0.5..0.53, "evening across the planet: ${across.clock}")
			assertTrue(SpaceClock.rate == 0.0, "the clock's at the game's pace again")
			if (sleeping === other) {
				gone(mars)
				succeed()
			} else sleeping = other
		}
	}

	/** Asleep by day: the clock runs to nightfall there and no farther, and it can be slept on from to the morning. */
	@GameTest(template = SMALL, batch = "astronautics_sleep_by_day", timeoutTicks = 1600)
	fun GameTestHelper.sleepByDayRunsToNightfall() {
		val mars = mars()
		val shape = PlanetGravity.of(mars)!!.shape
		val at = Vec3(shape.centreX.toDouble(), 64.0, shape.centreZ.toDouble())
		LocalTime.set(mars, at.x, at.z, 1000L)
		var ticks = 0
		onEachTick {
			val here = LocalTime.at(mars, at.x, at.z)!!
			if (!here.dark) {
				ticks++
				assertTrue(SleepWarp.toNight(mars, listOf(at)), "there's a night to wait for")
				return@onEachTick
			}
			SleepWarp.stop(level.server)
			CreateAstronautics.LOGGER.info("Sleep by day: nightfall ({}) after {} ticks", here.clock, ticks)
			// (Dark enough for a bed a little before the Sun's down, as it's light enough a little after it's up.)
			assertTrue(here.clock in 0.48..0.5, "stopped at nightfall, not past it: ${here.clock}")
			assertTrue(SpaceClock.rate == 0.0, "the clock's at the game's pace again")
			assertTrue(LocalTime.morning(mars, at.x, at.z, SleepWarp.LONGEST) != null, "a morning after it")
			gone(mars)
			succeed()
		}
	}
}
