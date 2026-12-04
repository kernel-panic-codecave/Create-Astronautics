package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * A star system's globes from inside it (Globes): a spectator put in home's system three radii off a body on its
 * sunward side, facing it (Earth, then Jupiter), and then facing the Sun: each fills a good part of the view
 * (screenshots kept to look at).
 */
@Suppress("unused")
class GlobeClientTest {
	@ClientGameTest
	fun ClientGameTestContext.globesFromNearby() {
		if (!ClientTestInput.selected("globesFromNearby")) return
		withTestWorld {
			command("gamemode spectator @a")
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val id = galaxy.home.id
			onServer { server -> SystemDimensions.level(server, id) }
			val key = SystemDimensions.key(id).location()
			val play = SystemDimensions.play(galaxy.system(galaxy.home))
			fun body(pick: (PlayBody) -> Boolean) = play.bodies.first(pick)

			/** To three of [target]'s radii off it on its sunward side (where it'll be a second on), facing it (or the Sun). */
			fun visit(target: PlayBody, name: String, faceSun: Boolean = false, radii: Double = 3.0): Double {
				var seconds = 0.0
				onServer { server -> seconds = server.overworld().gameTime / 20.0 + 1.0 }
				val at = DoubleArray(3).also { play.position(target, seconds, it) }
				val sun = DoubleArray(3).also { play.position(play.stars[0], seconds, it) }
				val toSun = DoubleArray(3) { sun[it] - at[it] }.let { v -> val l = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
				val eye = DoubleArray(3) { at[it] + toSun[it] * radii * target.radius }
				val look = if (faceSun) toSun else DoubleArray(3) { -toSun[it] }
				val yaw = Math.toDegrees(atan2(-look[0], look[2]))
				val pitch = Math.toDegrees(-asin(look[1].coerceIn(-1.0, 1.0)))
				command("execute in $key run tp @p ${eye[0]} ${eye[1]} ${eye[2]} ${"%.2f".format(yaw)} ${"%.2f".format(pitch)}")
				for (i in 0 until 600) {
					if (computeOnClient { it.level?.dimension()?.location() == key && SpaceSky.ready }) break
					waitTick()
				}
				waitTicks(20)
				val shot = takeScreenshot("globe_$name")
				// (How much of the middle of the view isn't black space: the globe, lit.)
				val filled = fraction(shot) { r, g, b -> r + g + b > 60 }
				CreateAstronautics.LOGGER.info("Globes: {} from {} blocks ({} radii), {} of the view lit", name, radii * target.radius, radii, "%.3f".format(filled))
				return filled
			}

			// (Earth's map made on the server from its generator: asked for when Earth's first drawn, waited for.)
			val home = body { it.body?.overworld == true }
			visit(home, "earth_before_map")
			var waited = 0
			while (waited < 2400 && computeOnClient { GlobeMaps.received.containsKey(id to home.path) } != true) { waitTick(); waited++ }
			check(waited < 2400) { "Earth's globe map never came" }
			CreateAstronautics.LOGGER.info("Globes: Earth's map came after {} ticks", waited)
			val earth = visit(home, "earth")
			visit(home, "earth_close", radii = 1.6)
			// (Mars: class K, its own surface (PlanetStyles.RUST): its map made from that, dry.)
			val mars = body { it.name == "Mars" }
			visit(mars, "mars_before_map")
			var marsWaited = 0
			while (marsWaited < 2400 && computeOnClient { GlobeMaps.received.containsKey(id to mars.path) } != true) { waitTick(); marsWaited++ }
			check(marsWaited < 2400) { "Mars's globe map never came" }
			val marsLit = visit(mars, "mars")
			check(marsLit > 0.05) { "Mars fills only $marsLit of the view from three radii" }
			val jupiter = visit(body { it.name == "Jupiter" }, "jupiter")
			val sun = visit(body { it.name == "Venus" }, "sun_from_venus", faceSun = true)
			check(earth > 0.05) { "Earth fills only $earth of the view from three radii" }
			check(jupiter > 0.05) { "Jupiter fills only $jupiter of the view from three radii" }
			check(sun > 0.002) { "the Sun shows in only $sun of the view from Venus" }
		}
	}
}
