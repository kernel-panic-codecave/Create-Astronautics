package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.sable.PlanetOrbitForces
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.sqrt

/** A planet's surface's gravity and its orbit's lift (PlanetGravity, PlanetOrbitForces; docs/space.md: the planet ↔ space boundary). */
@Suppress("unused")
class PlanetGravityGameTest {
	/**
	 * The overworld (Earth): Sable's gravity at sea level is Earth's real 9.81 blocks a second squared, less with height
	 * as GM / r²; its top plane's its lowest stable orbit (2.5 % of its radius over its sea, some 32 000); and there, over
	 * the equator, going east at orbital speed round the centre (the ground's turning taken off), the lift is the pull
	 * (to 0.1 %), while at rest over the ground it's the ground's turning's own, under 1 % of it.
	 */
	@GameTest(template = SMALL, batch = "relativity_planet_gravity", timeoutTicks = 20)
	fun GameTestHelper.orbitHoldsYouUpOnTheSurface() {
		val overworld = level.server.overworld()
		val planet = PlanetGravity.of(overworld)!!
		val sea = overworld.seaLevel.toDouble()
		val atSea = DimensionPhysicsData.getGravity(overworld, Vector3d(0.0, sea, 0.0), Vector3d())
		val top = SurfaceCrossing.top(overworld).toDouble()
		val high = DimensionPhysicsData.getGravity(overworld, Vector3d(0.0, top, 0.0), Vector3d())
		val r = planet.radius + (top - sea)
		// (The equator: the map's middle row.)
		val z = planet.shape.centreZ.toDouble()
		val ground = 2.0 * Math.PI / planet.day * r
		val orbital = sqrt(planet.gm / r)
		val lift = PlanetOrbitForces.lift(planet, Vector3d(0.0, top, z), Vector3d(orbital - ground, 0.0, 0.0))
		val atRest = PlanetOrbitForces.lift(planet, Vector3d(0.0, top, z), Vector3d())
		CreateAstronautics.LOGGER.info("Planet gravity: {} at sea, {} at its top plane {} ({} over its sea); orbit there {} blocks a second (ground {}), its lift {}, at rest {}",
			atSea.y, high.y, top, top - sea, orbital, ground, lift, atRest)
		val problems = ArrayList<String>()
		if (abs(-atSea.y - SphereFrames.EARTH_GRAVITY) > 0.01 * SphereFrames.EARTH_GRAVITY) problems += "gravity at sea ${atSea.y}, not −${SphereFrames.EARTH_GRAVITY}"
		if (abs(-high.y - planet.gm / (r * r)) > 1e-9) problems += "gravity at the top plane ${high.y}, not −${planet.gm / (r * r)}"
		if (abs((top - sea) - PlanetGravity.BOUNDARY_SHARE * planet.radius) > 1.0) problems += "its top plane ${top - sea} over its sea"
		if (abs(lift - (-high.y)) > 1e-3 * -high.y) problems += "orbit's lift $lift against the pull ${-high.y}"
		if (atRest > 0.01 * -high.y) problems += "at rest, a lift of $atRest"
		assertTrue(problems.isEmpty()) { problems.joinToString("; ") }
		succeed()
	}
}
