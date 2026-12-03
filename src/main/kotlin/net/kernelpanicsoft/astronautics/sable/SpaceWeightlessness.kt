package net.kernelpanicsoft.astronautics.sable

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import org.joml.Vector3d

/**
 * Ships in space are weightless. Sable's own gravity there is none (SpaceGravityMixin), but Immersive Portals:
 * Aeronautics steps every dimension's ships in one Rapier world, with one gravity: its first dimension's, the
 * overworld's ("the world steps with the FIRST chart's gravity"). In space, each ship is given the opposite of that
 * pull each physics step, so nothing's left of it. (Curved spacetime's pull is SableSpacetimeForces'.)
 */
object SpaceWeightlessness {
	fun onPrePhysicsTick(event: ForgeSablePrePhysicsTickEvent) {
		val system = event.physicsSystem
		val level = system.level
		if (!SpaceDimensions.isSpace(level)) return
		val pull = DimensionPhysicsData.getGravity(level.server.overworld(), Vector3d(), Vector3d())
		if (pull.lengthSquared() == 0.0) return
		val container = SubLevelContainer.getContainer(level) ?: return
		val impulse = Vector3d()
		val none = Vector3d()
		for (ship in container.allSubLevels) {
			if (ship.isRemoved) continue
			val mass = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: continue
			// (Not woken: a resting ship's body sleeps, and doesn't fall either.)
			system.getPhysicsHandle(ship as ServerSubLevel).applyLinearAndAngularImpulse(impulse.set(pull).mul(-mass * event.timeStep), none, false)
		}
	}
}
