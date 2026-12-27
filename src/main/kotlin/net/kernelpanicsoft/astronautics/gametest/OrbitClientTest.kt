package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import org.joml.Vector3d

/** Your orbit in a star system (OrbitTracker): the body it's round, and its path ahead. */
@Suppress("unused")
class OrbitClientTest {
	/**
	 * Into home's system (as systemDropIn), then put just off Earth's globe (looking at it), the path shown (F3 + O): the
	 * orbit's reckoned round Earth, its path drawn.
	 */
	@ClientGameTest
	fun ClientGameTestContext.orbitRoundEarth() {
		if (!ClientTestInput.selected("orbitRoundEarth")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics space enter")
			for (i in 0 until 100) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTick()
			}
			waitTicks(20)
			val cell = computeOnClient { it.level!!.dimension() }
			// (Into the system: its boundary's sphere, flown in from just outside.)
			for (i in 0 until 400) {
				runOnClient { it.player!!.deltaMovement = it.player!!.position().normalize().scale(-2.0) }
				waitTick()
				if (computeOnClient { it.level!!.dimension() } != cell) break
			}
			waitTicks(10)
			val system = computeOnClient { it.level!!.dimension() }
			check(SystemDimensions.starOf(system) != null) { "not in a system: ${system.location()}" }
			val earth = computeOnClient { level ->
				val l = level.level!!
				val play = SystemBodies.system(l)!!
				val body = play.bodies.single { it.body?.overworld == true }
				SystemBodies.place(play, body, SystemBodies.seconds(l)) to body.radius
			}
			val (centre, radius) = earth
			// (Off its globe toward the star, looking back at it.)
			val out = centre.length()
			val at = Vector3d(centre).mul(1.0 - 3.0 * radius / out)
			command("execute in ${system.location()} run tp @p ${at.x} ${at.y} ${at.z} facing ${centre.x} ${centre.y} ${centre.z}")
			runOnClient { if (!OrbitTracker.shown) OrbitTracker.toggle() }
			waitTicks(40)
			val orbit = computeOnClient { OrbitTracker.current }
			// (Looking along the path, a little way ahead, to see it drawn.)
			orbit?.points?.getOrNull(minOf(40, orbit.points.size - 1))?.let { p ->
				command("execute in ${system.location()} run tp @p ${at.x} ${at.y} ${at.z} facing ${centre.x + p[0]} ${centre.y + p[1]} ${centre.z + p[2]}")
				waitTicks(5)
			}
			takeScreenshot("orbit_round_earth")
			runOnClient { if (OrbitTracker.shown) OrbitTracker.toggle() }
			CreateAstronautics.LOGGER.info("Orbit: round {}, e {}, periapsis {}, {} points, {}", orbit?.reference?.name, orbit?.state?.e, orbit?.state?.periapsis, orbit?.points?.size, orbit?.ends)
			check(orbit != null) { "no orbit reckoned" }
			check(orbit.reference.name == "Earth") { "reckoned round ${orbit.reference.name}, not Earth" }
			check(orbit.points.size > 10) { "its path has ${orbit.points.size} points" }
		}
	}
}
