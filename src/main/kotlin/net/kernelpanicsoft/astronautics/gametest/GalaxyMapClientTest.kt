package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import org.lwjgl.glfw.GLFW

/**
 * The galaxy's debug map (GalaxyMapScreen) on the client's own copy of the galaxy (sent its parameters on joining):
 * from above, edge on, and zoomed in to home's stars, each a screenshot; the map drew something each time.
 */
@Suppress("unused")
class GalaxyMapClientTest {
	@ClientGameTest
	fun ClientGameTestContext.galaxyMap() {
		if (!ClientTestInput.selected("galaxyMap")) return
		withTestWorld {
			// (The galaxy's parameters come with joining.)
			for (i in 0 until 100) {
				if (computeOnClient { GalaxyWorld.client != null }) break
				waitTick()
			}
			val galaxy = computeOnClient { GalaxyWorld.client } ?: error("the client wasn't sent the galaxy")
			runOnClient { it.setScreen(GalaxyMapScreen(galaxy)) }
			waitTicks(120)
			val lit = { name: String -> fraction(takeScreenshot(name)) { r, g, b -> r + g + b > 60 } }
			val tilted = lit("galaxy_map_tilted")
			runOnClient { (it.screen as GalaxyMapScreen).look(0.0, 0.0, 0.0, 2.0 * galaxy.radius, 1.5) }
			waitTicks(10)
			val above = lit("galaxy_map_above")
			runOnClient { (it.screen as GalaxyMapScreen).look(0.0, 0.0, 0.0, 2.0 * galaxy.radius, 0.02) }
			waitTicks(10)
			val edge = lit("galaxy_map_edge")
			// (Sectors as tiles round home, then a sector's stars coming in.)
			val home0 = galaxy.position(galaxy.home, 0.0)
			runOnClient { (it.screen as GalaxyMapScreen).look(home0[0], home0[1], home0[2], 15.0 * galaxy.sectors.size, 0.5) }
			waitTicks(100)
			val tiles = lit("galaxy_map_tiles")
			runOnClient { (it.screen as GalaxyMapScreen).look(home0[0], home0[1], home0[2], 2.5 * galaxy.sectors.size, 0.5) }
			waitTicks(100)
			lit("galaxy_map_sector")
			runOnClient { (it.screen as GalaxyMapScreen).keyPressed(GLFW.GLFW_KEY_H, 0, 0) }
			waitTicks(100)
			val home = lit("galaxy_map_home")
			// (A search: home's neighbours by a bit of the first one's name.)
			runOnClient { (it.screen as GalaxyMapScreen).type("sol") }
			waitTicks(40)
			val results = computeOnClient { (it.screen as GalaxyMapScreen).results }
			takeScreenshot("galaxy_map_search")
			runOnClient { it.setScreen(null) }
			CreateAstronautics.LOGGER.info("Galaxy map: lit fraction tilted {}, above {}, edge on {}, tiles {}, home {}; search 'sol': {}",
				"%.3f".format(tilted), "%.3f".format(above), "%.3f".format(edge), "%.3f".format(tiles), "%.4f".format(home), results)
			check(tilted > 0.02) { "the map is dark ($tilted)" }
			check(home > 0.0005) { "no stars round home ($home)" }
			check(results.any { it.startsWith("Sol") }) { "searching for sol didn't find home: $results" }

			// (A Milky Way's centre: its sector holds far more stars than the map shows at once, so the cells round the
			// focus are shown instead.)
			val milkyWay = Galaxy(GalaxyParameters(galaxy.seed, GalaxyPresets.MILKY_WAY, GalaxyPresets.MILKY_WAY_STARS))
			runOnClient { it.setScreen(GalaxyMapScreen(milkyWay)) }
			waitTicks(5)
			runOnClient { (it.screen as GalaxyMapScreen).look(1.0, 0.0, 1.0, 1.2 * milkyWay.sectors.size, 0.5) }
			for (i in 0 until 600) {
				if (computeOnClient { (it.screen as GalaxyMapScreen).starsShownCount > 0 }) break
				waitTick()
			}
			waitTicks(20)
			takeScreenshot("galaxy_map_core")
			val core = computeOnClient { (it.screen as GalaxyMapScreen).starsShownCount }
			val crowded = computeOnClient { (it.screen as GalaxyMapScreen).crowdedOut }
			runOnClient { it.setScreen(null) }
			CreateAstronautics.LOGGER.info("Galaxy map: the Milky Way's core sector shows {} stars (too many: {})", core, crowded)
			check(core > 1000 && !crowded) { "the Milky Way's core showed $core stars (too many: $crowded)" }
		}
	}
}
