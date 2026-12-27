package net.kernelpanicsoft.astronautics.sable

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A planet's surface is flat, its globe round (docs/space.md: the planet ↔ space boundary): going round it, a ship's
 * path curves with the ground under it, so the planet's pull is less by v² / r, v its speed round the planet's centre
 * (its own over the ground and the ground's turning with the planet, ω r cos φ east) and r its distance from the
 * centre. Given each physics step as a lift: at orbital speed it's the pull, and a ship coasting at the orbit boundary
 * there stays up, as it will in orbit once it's crossed into a frame.
 */
object PlanetOrbitForces {
	/** The lift (blocks a second squared, up) on a thing at [at] in [planet]'s surface level moving [velocity] (a second) over it. */
	fun lift(planet: PlanetGravity.Planet, at: Vector3dc, velocity: Vector3dc): Double {
		val r = planet.radius + (at.y() - planet.sea)
		// (The ground goes true east with the planet's turning.)
		val turning = 2.0 * PI / planet.day * r * cos(planet.latitude(at.x(), at.z()))
		val off = planet.north(at.x(), at.z())
		val east = velocity.x() + turning * cos(off)
		val north = -velocity.z() - turning * sin(off)
		return (east * east + north * north) / r
	}

	fun onPrePhysicsTick(event: ForgeSablePrePhysicsTickEvent) {
		val system = event.physicsSystem
		val level = system.level
		val planet = PlanetGravity.of(level) ?: return
		val container = SubLevelContainer.getContainer(level) ?: return
		val dt = event.timeStep
		val velocity = Vector3d()
		for (subLevel in container.allSubLevels) {
			if (subLevel.isRemoved) continue
			val mass = subLevel.massTracker
			if (mass.isInvalid) continue
			val com = mass.centerOfMass ?: continue
			val pose = subLevel.logicalPose()
			val at = pose.transformPosition(Vector3d(com))
			system.getPhysicsHandle(subLevel).getLinearVelocity(velocity)
			val lift = lift(planet, at, velocity)
			if (lift <= 0.0) continue
			val impulse = pose.transformNormalInverse(Vector3d(0.0, lift * mass.mass * dt, 0.0))
			subLevel.getOrCreateQueuedForceGroup(AstronauticsForceGroups.SPACETIME_CURVATURE.get()).applyAndRecordPointForce(com, impulse)
		}
	}
}
