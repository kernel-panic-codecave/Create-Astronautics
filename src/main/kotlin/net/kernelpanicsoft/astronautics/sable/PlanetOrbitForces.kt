package net.kernelpanicsoft.astronautics.sable

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import org.joml.Vector3d
import org.joml.Vector3dc
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A planet's surface is flat, its globe round (docs/space.md: the planet ↔ space boundary): going round it, a ship's
 * path curves with the ground under it, so the planet's pull is less by v² / r, v its speed round the planet's centre
 * (its own over the ground and the ground's turning with the planet, ω r cos φ east) and r its distance from the
 * centre. Given each physics step as a lift: at orbital speed it's the pull, and a ship coasting at the orbit boundary
 * there stays up, as it will in orbit once it's crossed into a frame.
 *
 * Its pull's its own, and less with height: Sable's is one for the whole level, and whichever it had as that was made ([began]), so the
 * difference is given here.
 *
 * And its drag's its air's: Sable slows all in a level alike, however high; here that's as the air is there, thinning to
 * nothing on the way up, and none on a world without any.
 */
object PlanetOrbitForces {
	/** What Sable pulls all in a level by, up (blocks a second squared). */
	private val pulls = Collections.synchronizedMap(WeakHashMap<Level, Double>())

	/** [level]'s physics are made, pulling all in it by [up]. */
	fun began(level: ServerLevel, up: Double) { pulls[level] = up }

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

	/** The most air that's felt as drag (Earth's sea's, 1): Venus' would stop a ship dead. */
	private const val THICKEST = 10.0

	/** What's to be given back of (or taken as well as) the [drag] Sable slows everything by, a share of its speed a second, at height [y] on [planet]. */
	fun thinned(planet: PlanetGravity.Planet, y: Double, drag: Double): Double = drag * (1.0 - min(planet.pressure(y), THICKEST))

	fun onPrePhysicsTick(event: ForgeSablePrePhysicsTickEvent) {
		val system = event.physicsSystem
		val level = system.level
		val planet = PlanetGravity.of(level) ?: return
		val container = SubLevelContainer.getContainer(level) ?: return
		val dt = event.timeStep
		val velocity = Vector3d()
		val pull = pulls[level]
		val drag = DimensionPhysicsData.getUniversalDrag(level)
		for (subLevel in container.allSubLevels) {
			if (subLevel.isRemoved) continue
			val mass = subLevel.massTracker
			if (mass.isInvalid) continue
			val com = mass.centerOfMass ?: continue
			val pose = subLevel.logicalPose()
			val at = pose.transformPosition(Vector3d(com))
			system.getPhysicsHandle(subLevel).getLinearVelocity(velocity)
			val given = velocity.mul(thinned(planet, at.y, drag), Vector3d()).add(0.0, max(lift(planet, at, velocity), 0.0) + (if (pull != null) -planet.gravity(at.y) - pull else 0.0), 0.0)
			if (given.lengthSquared() < 1e-18) continue
			val impulse = pose.transformNormalInverse(given.mul(mass.mass * dt))
			subLevel.getOrCreateQueuedForceGroup(AstronauticsForceGroups.SPACETIME_CURVATURE.get()).applyAndRecordPointForce(com, impulse)
		}
	}
}
