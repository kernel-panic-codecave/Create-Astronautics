package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitPrediction
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions

/** Your orbit in a star system (OrbitTracker): the body it's round, and its path ahead. */
@Suppress("unused")
class OrbitClientTest {
	/**
	 * In a frame on a low orbit round Earth (planet orbit), looking along it, the path shown (F3 + O): the orbit's reckoned
	 * round Earth in its system's map, as round and as high as it was put on, its lap done; its path drawn.
	 */
	@ClientGameTest
	fun ClientGameTestContext.orbitRoundEarth() {
		if (!ClientTestInput.selected("orbitRoundEarth")) return
		withTestWorld {
			command("gamemode spectator @a")
			val earth = computeOnClient {
				val galaxy = GalaxyWorld.client!!
				SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
			}
			command("execute as @p at @p run astronautics planet orbit ${earth.path}")
			for (i in 0 until 40) {
				if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break
				waitTicks(5)
			}
			val frame = computeOnClient { it.level!!.dimension() }
			check(LocalFrames.idOf(frame) != null) { "not in a frame: ${frame.location()}" }
			// (East, the way it goes, and a little down, toward the ground it goes over.)
			runOnClient { it.player!!.yRot = 180f; it.player!!.xRot = 10f; if (!OrbitTracker.shown) OrbitTracker.toggle() }
			waitTicks(60)
			val orbit = computeOnClient { OrbitTracker.current }
			takeScreenshot("orbit_round_earth")
			runOnClient { it.options.hideGui = false; if (!it.debugOverlay.showDebugScreen()) it.debugOverlay.toggleOverlay() }
			waitTicks(10)
			takeScreenshot("orbit_round_earth_f3")
			runOnClient { if (it.debugOverlay.showDebugScreen()) it.debugOverlay.toggleOverlay() }
			runOnClient { if (OrbitTracker.shown) OrbitTracker.toggle() }
			check(orbit != null) { "no orbit reckoned" }
			val radius = SphereFrames.trueRadius(earth)
			val low = orbit.state.periapsis * SphereFrames.SYSTEM_GRID - radius
			val high = orbit.state.apoapsis * SphereFrames.SYSTEM_GRID - radius
			CreateAstronautics.LOGGER.info("Orbit: round {}, e {}, {} to {} blocks above, a lap {} s, {} points, {}", orbit.reference.name, orbit.state.e, low, high,
				orbit.state.period, orbit.points.size, orbit.ends)
			check(orbit.reference.name == earth.name) { "reckoned round ${orbit.reference.name}, not ${earth.name}" }
			check(orbit.state.e < 0.005) { "put on a round orbit, it's reckoned at e ${orbit.state.e}" }
			check(low > 10_000.0 && high < 60_000.0) { "$low to $high blocks above, not some 20,000 over its shell" }
			check(orbit.ends == OrbitPrediction.End.LAP) { "its path ends as ${orbit.ends}, not a lap done" }
			check(orbit.points.size > 100) { "its path has ${orbit.points.size} points" }
		}
	}
}
