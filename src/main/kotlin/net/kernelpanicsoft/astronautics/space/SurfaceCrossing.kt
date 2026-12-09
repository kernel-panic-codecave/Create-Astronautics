package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.EntityTickEvent
import org.joml.Matrix3d
import org.joml.Quaterniond
import java.util.WeakHashMap

/**
 * The planet ↔ space boundary (docs/space.md) for everything but ships: in through the shell [SHELL] blocks over a
 * planet's globe in its sphere of influence (SphereFrames) is down through its surface's top plane ([TOP] under the
 * level's build height), and up through the plane is out through the shell. Each thing in a sphere carries its own
 * chart of the planet's map ([GlobeChart], started at the true place under it as it arrives, as its client's globe is):
 * where it comes down is the map's place under it, what the globe showed. Height over the plane is height over the
 * shell; its motion and look go through the shell's east, north and up there, which are the plane's +x, −z and +y (a
 * player's frame turned so, PlayerOrientation, so it keeps its look and motion as its own), its motion over the ground
 * kept ([ground]: the globe turns, the surface level doesn't; a player's told the change, its client keeping its motion).
 * (A player has no patch: one under them made Immersive Portals' chunk loading deadlock the level's generation.) It arrives [PAST] blocks
 * beyond the other side, so nothing flickers back; the far side's loaded ahead as it nears ([WARM]).
 *
 * Up from the surface, it comes out over the place's own latitude and longitude, its chart started there.
 */
object SurfaceCrossing {
	/** How far over a globe the shell is (blocks). */
	const val SHELL = 64.0

	/** How far under a surface's build height its top plane is (blocks). */
	const val TOP = 8

	/** How far past the other side a thing arrives (blocks). */
	private const val PAST = 2.0

	/** How far ahead of the boundary the other side's loaded (blocks). */
	private const val WARM = 48.0

	/** Each thing's chart, in the sphere it's in. */
	private class Tracked(val sphere: ResourceKey<Level>, val chart: GlobeChart)

	private val charts = WeakHashMap<Entity, Tracked>()

	/** [entity]'s chart, if it's in a sphere of influence and has one (for tests). */
	fun chartOf(entity: Entity): GlobeChart? = charts[entity]?.takeIf { it.sphere == entity.level().dimension() }?.chart

	/** A surface's top plane's height (the build height less [TOP]). */
	fun top(level: Level): Int = level.maxBuildHeight - TOP

	fun cross(event: EntityTickEvent.Pre) {
		val entity = event.entity
		val level = entity.level() as? ServerLevel ?: return
		if (entity is qouteall.imm_ptl.core.portal.Portal || entity.isPassenger || entity.isRemoved) return
		// (A player's place this tick kept, after this tick's crossing's worked out from last tick's.)
		if (entity is ServerPlayer) {
			try {
				crossOne(entity, level)
			} finally {
				lastPlace[entity] = entity.level().dimension() to entity.position()
			}
			return
		}
		crossOne(entity, level)
	}

	private fun crossOne(entity: Entity, level: ServerLevel) {
		// (Over a ship's patch, the patch carries it: BoundaryPatches, so a ship's riders go with it.)
		if (BoundaryPatches.covers(level, entity.position(), 8.0)) return
		if (SphereFrames.anchorOf(level.dimension()) != null) down(entity, level)
		else up(entity, level)
	}

	/** In a sphere of influence: its chart carried along, and through the shell if it's gone in. */
	private fun down(entity: Entity, level: ServerLevel) {
		val galaxy = GalaxyWorld.of(level.server)
		val (system, body) = SphereFrames.body(galaxy, level.dimension()) ?: return
		val t = SystemBodies.seconds(level)
		val spin = system.spin(body, t)
		val halfHeight = entity.bbHeight / 2.0
		val centre = entity.position().add(0.0, halfHeight, 0.0)
		val chart = follow(entity, level) ?: return
		val shell = body.radius + SHELL
		val r = centre.length()
		val velocity = motion(entity)
		if (r > shell + WARM || velocity.dot(centre) >= 0.0) return
		val galaxyBody = body.body ?: return
		val star = SphereFrames.anchorOf(level.dimension())!!.first
		val surface = PlanetSurfaces.surface(level.server, star, galaxyBody) ?: return
		val shape = GlobeMaps.shapeOf(galaxyBody)
		val x = shape.centreX - shape.half + chart.u * shape.side
		val z = shape.centreZ - shape.half + chart.v * shape.side
		val depth = shell - r
		val y = top(surface) - depth - PAST
		if (r > shell) {
			Throats.warm(surface, Vec3(x, top(surface).toDouble(), z))
			return
		}
		val frame = DoubleArray(9).also { chart.frame(spin, it) }
		val toSurface = shellToPlane(frame)
		// (Its motion over the ground under it: the ground's turning with the planet taken off.)
		val spinning = ground(centre, system.day(body))
		val overGround = velocity.subtract(spinning)
		val moved = Throats.send(entity, surface, Vec3(x, y, z), halfHeight, along(toSurface, overGround), along(toSurface, entity.lookAngle))
		// (A player keeps its own motion (its client's): the ground's taken off it there.)
		if (entity is ServerPlayer) PlayerOrientation.turn(entity, Quaterniond().setFromNormalized(toSurface), surface.dimension(),
			along(toSurface, spinning).scale(-1.0))
		charts.remove(moved)
	}

	/** On a planet's surface: out through its top plane into its sphere of influence, if it's gone up through it. */
	private fun up(entity: Entity, level: ServerLevel) {
		val halfHeight = entity.bbHeight / 2.0
		val centre = entity.position().add(0.0, halfHeight, 0.0)
		val top = top(level)
		if (centre.y < top - WARM) return
		val velocity = motion(entity)
		if (velocity.y <= 0.0) return
		val (star, galaxyBody) = PlanetSurfaces.bodyOf(level.server, level.dimension()) ?: return
		val sphere = SphereFrames.level(level.server, star, galaxyBody.path)
		val (system, body) = SphereFrames.body(GalaxyWorld.of(level.server), sphere.dimension()) ?: return
		val shape = GlobeMaps.shapeOf(galaxyBody)
		val u = (centre.x - (shape.centreX - shape.half)) / shape.side
		val v = (centre.z - (shape.centreZ - shape.half)) / shape.side
		val spin = system.spin(body, SystemBodies.seconds(sphere))
		val chart = GlobeChart().also { it.startAt(u, v) }
		val frame = DoubleArray(9).also { chart.frame(spin, it) }
		val r = body.radius + SHELL + (centre.y - top) + PAST
		val at = Vec3(frame[0] * r, frame[1] * r, frame[2] * r)
		if (centre.y < top) {
			Throats.warm(sphere, at)
			return
		}
		val toSphere = shellToPlane(frame).transpose()
		// (Its motion over the ground, and the ground's turning with the planet put back.)
		val spinning = ground(at, system.day(body))
		val moving = along(toSphere, velocity).add(spinning)
		val moved = Throats.send(entity, sphere, at, halfHeight, moving, along(toSphere, entity.lookAngle))
		if (entity is ServerPlayer) PlayerOrientation.turn(entity, Quaterniond().setFromNormalized(toSphere), sphere.dimension(), spinning)
		charts[moved] = Tracked(sphere.dimension(), chart)
	}

	/**
	 * The turn from the shell's axes there to the plane's: its east [frame] 3..5 to +x, its up (out) 0..2 to +y, its
	 * north 6..8 to −z (both right-handed: east × up is south either side).
	 */
	/** In a sphere of influence: [entity]'s chart, carried to where it is now (started there, if it's just come). */
	private fun follow(entity: Entity, level: ServerLevel): GlobeChart? {
		val (system, body) = SphereFrames.body(GalaxyWorld.of(level.server), level.dimension()) ?: return null
		val centre = entity.position().add(0.0, entity.bbHeight / 2.0, 0.0)
		val tracked = charts[entity]?.takeIf { it.sphere == level.dimension() }
			?: Tracked(level.dimension(), GlobeChart()).also { charts[entity] = it }
		tracked.chart.follow(doubleArrayOf(centre.x, centre.y, centre.z), system.spin(body, SystemBodies.seconds(level)))
		return tracked.chart
	}

	/** Where each player was last tick (their level and place), for their motion. */
	private val lastPlace = WeakHashMap<ServerPlayer, Pair<ResourceKey<Level>, Vec3>>()

	/**
	 * [entity]'s motion along its level's axes, blocks a tick: a player's from where it was last tick (its client moves
	 * it: the server's own velocity and old place for it don't follow).
	 */
	private fun motion(entity: Entity): Vec3 {
		if (entity !is ServerPlayer) return PlayerOrientation.velocity(entity)
		val (level, then) = lastPlace[entity] ?: return Vec3.ZERO
		return if (level == entity.level().dimension()) entity.position().subtract(then) else Vec3.ZERO
	}

	fun shellToPlane(frame: DoubleArray): Matrix3d = Matrix3d().apply {
		setRow(0, frame[3], frame[4], frame[5])
		setRow(1, frame[0], frame[1], frame[2])
		setRow(2, -frame[6], -frame[7], -frame[8])
	}

	/**
	 * How fast the ground turning with its planet moves at [at] (from the planet's centre, the sphere's axes), blocks a
	 * tick: ω × r, ω north (the planet turns east) at a turn a [day] (seconds).
	 */
	fun ground(at: Vec3, day: Double): Vec3 {
		val omega = 2.0 * Math.PI / day / 20.0
		return Vec3(omega * at.z, 0.0, -omega * at.x)
	}

	private fun along(m: Matrix3d, v: Vec3): Vec3 = org.joml.Vector3d(v.x, v.y, v.z).let { m.transform(it); Vec3(it.x, it.y, it.z) }

	fun init() {
		NeoForge.EVENT_BUS.addListener(::cross)
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { charts.clear(); lastPlace.clear() }
	}
}
