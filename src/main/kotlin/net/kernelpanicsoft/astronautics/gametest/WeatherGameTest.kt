package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalTime
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.Weather
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.phys.Vec3
import java.util.Random

/** Weather by region (Weather, WeatherField; docs/space.md), on an Earth-like planet of another star's (a test world's overworld is flat, and keeps the game's). */
@Suppress("unused")
class WeatherGameTest {
	/** The surface of the first planet found round a star near home of a class it rains on ([letters]). */
	private fun GameTestHelper.planet(letters: String): ServerLevel {
		val galaxy = GalaxyWorld.of(level.server)
		val home = galaxy.position(galaxy.home, 0.0)
		val (star, body) = galaxy.near(home[0], home[1], home[2], REACH * galaxy.cellSize).asSequence().flatMap { star -> galaxy.system(star).bodies.asSequence().map { star.id to it } }
			.first { (_, body) -> !body.build.giant && !body.overworld && body.planetClass.letter in letters }
		CreateAstronautics.LOGGER.info("Weather's planet: {} (class {})", body.name, body.planetClass.letter)
		return PlanetSurfaces.surface(level.server, star, body)!!
	}

	private fun gone(level: ServerLevel) = PlanetSurfaces.remove(level.server, level.dimension().location().path.substringAfter('/'))

	private fun <T> asking(level: ServerLevel, at: Vec3, ask: () -> T): T {
		val before = LocalTime.enter(level, at.x, at.y, at.z)
		try {
			return ask()
		} finally {
			LocalTime.leave(before)
		}
	}

	/** Places all over [level]'s planet, short of its poles. */
	private fun places(level: ServerLevel): Sequence<Vec3> {
		val shape = PlanetGravity.of(level)!!.shape
		val random = Random(11)
		return generateSequence { Vec3(shape.centreX + (random.nextDouble() - 0.5) * shape.side, 64.0, shape.centreZ + (random.nextDouble() - 0.5) * shape.sideZ * 0.9) }.take(20_000)
	}

	/**
	 * Rain at one place and none at another, of the same level at the same time, for whatever's asking there; as much of
	 * it as the climate has; /weather over all of that planet and no other for its time, then its own again; standing
	 * still with the gamerule off; and a storm by day slept through to its end.
	 */
	@GameTest(template = SMALL, batch = "astronautics_weather", timeoutTicks = 1200)
	fun GameTestHelper.weatherByPlace() {
		val server = level.server
		val planet = planet("MO")
		val rule = server.gameRules.getRule(GameRules.RULE_WEATHER_CYCLE)
		val was = rule.get()
		rule.set(true, server)
		var wet = Vec3.ZERO
		var dry = Vec3.ZERO
		var stopped = Double.NaN
		fun command(text: String) = server.commands.performPrefixedCommand(server.createCommandSourceStack().withLevel(planet).withPosition(dry).withSuppressedOutput(), text)
		fun rain(at: Vec3) = asking(planet, at) { planet.getRainLevel(1f) }
		var tick = 0
		onEachTick {
			when (tick++) {
				2 -> {
					assertTrue(Weather.has(planet), "a planet has its places' weather")
					// (The tests' own overworld goes round if it was made since worlds do, and has the game's weather if not.)
					assertTrue(Weather.has(level) == PlanetSurfaces.ownWraps(server), "the overworld has its places' weather only if it goes round")
					val t = SpaceClock.now(server)
					fun lasting(at: Vec3) = listOf(0.0, 15.0, 30.0, 60.0).map { Weather.at(planet, at.x, at.z, t + it)!!.rain }
					wet = places(planet).first { lasting(it).min() > 0.95 }
					dry = places(planet).first { lasting(it).max() == 0.0 }
					val raining = places(planet).take(4000).count { rain(it) > 0.2f } / 4000.0
					CreateAstronautics.LOGGER.info("Weather by place: rain at {}, none at {}; raining at {} of all places on the map", wet, dry, raining)
					assertTrue(asking(planet, wet) { planet.isRaining } && !asking(planet, dry) { planet.isRaining }, "rain at one place, not the other")
					assertTrue(raining in 0.05..0.45, "raining at $raining of its places")
					for (at in listOf(wet, dry)) {
						val pos = BlockPos.containing(at.x, 318.0, at.z)
						planet.getChunk(pos)
						val falls = planet.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.RAIN
						assertTrue(planet.isRainingAt(pos) == (at == wet && falls), "raining at a block ${planet.isRainingAt(pos)}, there $falls")
					}
					// (A storm by day somewhere: dark enough to sleep, and over when it's morning.)
					val storm = places(planet).firstOrNull { Weather.storms(planet, it.x, it.z, t) && LocalTime.at(planet, it.x, it.z)?.dark == false }
					if (storm != null) {
						val over = LocalTime.morning(planet, storm.x, storm.z, 86_400.0)
						CreateAstronautics.LOGGER.info("A storm by day at {}, over in {} s", storm, over?.minus(t))
						assertTrue(asking(planet, storm) { planet.isThundering && !planet.isDay }, "a storm's dark enough to sleep by day")
						assertTrue(over != null && over > t && !Weather.storms(planet, storm.x, storm.z, over), "slept through to its end")
					}
					command("weather thunder 20s")
				}
				200 -> {
					assertTrue(asking(planet, dry) { planet.isThundering } && asking(planet, wet) { planet.isThundering }, "/weather thunder is everywhere: ${rain(dry)}")
					assertTrue(!level.levelData.isThundering, "and not in the overworld")
				}
				460 -> {
					assertTrue(rain(dry) < 0.05f && rain(wet) > 0.2f, "its own weather again after it: ${rain(dry)}, ${rain(wet)}")
					command("weather clear")
				}
				600 -> {
					assertTrue(rain(wet) == 0f, "/weather clear is everywhere: ${rain(wet)}")
					planet.resetWeatherCycle()
					assertTrue(rain(wet) > 0.2f, "taken off again: ${rain(wet)}")
					rule.set(false, server)
				}
				603 -> {
					stopped = rain(wet).toDouble()
					SpaceClock.skip(server, 20.0 * 40_000.0)
				}
				605 -> {
					assertTrue(rain(wet).toDouble() == stopped, "standing still with the gamerule off: $stopped, then ${rain(wet)}")
					rule.set(was, server)
					gone(planet)
					succeed()
				}
			}
		}
	}

	private companion object {
		/** How far to look for a planet (the galaxy's cells). */
		const val REACH = 4.0
	}
}
