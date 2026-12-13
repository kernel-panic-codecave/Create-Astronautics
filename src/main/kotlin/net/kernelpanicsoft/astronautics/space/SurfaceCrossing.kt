package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.throat.Throats
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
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
 * The planet ↔ space boundary (docs/space.md) for everything but ships: in through the shell over a planet's globe in
 * its sphere of influence (SphereFrames) is down through its surface's top plane ([top]: over its build height in the
 * empty sky), and up through the plane is out through the shell. The shell's as high over the globe as the plane over
 * the surface's sea ([shellHeight]): the globe's the sea, a height the same either side. Each thing in a sphere carries its own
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
	/**
	 * A surface's top plane's height: over its build height, in the empty sky (nothing's built up there; things fly there
	 * as anywhere), the sky fading from day's blue to space's black as you climb to it; near enough the ground that
	 * what's across is in view from the hills.
	 */
	const val PLANE = 384

	/** How far over [surface]'s globe its shell is (blocks): its top plane over its sea, so a height's the same either side. */
	fun shellHeight(surface: Level): Double = (top(surface) - surface.seaLevel).toDouble()

	/** Each sphere of influence's shell's height over its globe, once its surface's known ([shellHeight]). */
	private val shellHeights = java.util.concurrent.ConcurrentHashMap<ResourceKey<Level>, Double>()

	/** [sphere]'s shell's height over its globe, its surface [surface] (looked for once). */
	fun shellHeight(sphere: ResourceKey<Level>, surface: () -> Level?): Double? =
		shellHeights[sphere] ?: surface()?.let { shellHeight(it) }?.also { shellHeights[sphere] = it }

	/** How far over its build height a surface's top plane is at least (a level taller than most). */
	private const val PLANE_OVER_BUILD = 64

	/** How far under the shell a thing's taken to have gone, at most (blocks): a tick's fall, and more. */
	private const val MOST_DEPTH = 64.0

	/** How far past the other side a thing arrives (blocks). */
	private const val PAST = 2.0

	/** How far ahead of the boundary the other side's loaded (blocks). */
	private const val WARM = 48.0

	/** Each thing's chart, in the sphere it's in. */
	private class Tracked(val sphere: ResourceKey<Level>, val chart: GlobeChart)

	private val charts = WeakHashMap<Entity, Tracked>()

	/** [entity]'s chart, if it's in a sphere of influence and has one (for tests). */
	fun chartOf(entity: Entity): GlobeChart? = charts[entity]?.takeIf { it.sphere == entity.level().dimension() }?.chart

	/** Things through the shell waiting for where they'll come out to load, since when (their level's game time). */
	private val waiting = WeakHashMap<Entity, Long>()

	/** How long a thing waits for where it'll come out to load (ticks) before it's sent on regardless. */
	private const val MOST_WAIT_TICKS = 100L

	/** How soon before a thing crosses down (ticks) where it'll come out is warmed, and how often while it nears it. */
	private const val WARM_LEAD_TICKS = 100.0
	private const val WARM_EVERY = 5L

	/** A surface's top plane's height ([PLANE], or [PLANE_OVER_BUILD] over a taller level's build height). */
	fun top(level: Level): Int = maxOf(PLANE, level.maxBuildHeight + PLANE_OVER_BUILD)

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
		val spin = SphereFrames.spin(system, body, t)
		val halfHeight = entity.bbHeight / 2.0
		val centre = entity.position().add(0.0, halfHeight, 0.0)
		val chart = follow(entity, level) ?: return
		val galaxyBody = body.body ?: return
		val star = SphereFrames.anchorOf(level.dimension())!!.first
		val shell = SphereFrames.trueRadius(body) + (shellHeight(level.dimension()) { PlanetSurfaces.surface(level.server, star, galaxyBody) } ?: return)
		val r = centre.length()
		val velocity = motion(entity)
		if (velocity.dot(centre) >= 0.0) return
		// (How soon it reaches the shell, straight in at its speed inward.)
		val inward = -velocity.dot(centre) / r
		if (r > shell && (inward <= 0.0 || (r - shell) / inward > WARM_LEAD_TICKS)) return
		val surface = PlanetSurfaces.surface(level.server, star, galaxyBody) ?: return
		val shape = GlobeMaps.shapeOf(body)
		val x = shape.centreX - shape.half + chart.u * shape.side
		val z = shape.centreZ - shape.halfZ + chart.v * shape.sideZ
		// (As far under the plane as it's gone under the shell; one found deeper than a crossing makes (put there), just
		// under the plane, not out of the world.)
		val depth = (shell - r).coerceAtMost(MOST_DEPTH)
		val y = top(surface) - depth - PAST
		if (r > shell) {
			// (Where it'll come out, warmed ahead: the place it'll be over as the planet's turned when it gets there
			// (its chart carried on along its path, the planet turned on), so it barely moves as it nears: one chunk asked
			// for, not a new one each tick as the ground turns under it.)
			val ahead = (r - shell) / inward
			val at = centre.add(velocity.scale(ahead))
			val then = chart.copy().also { it.follow(doubleArrayOf(at.x, at.y, at.z), SphereFrames.spin(system, body, t + ahead / 20.0)) }
			val there = Vec3(shape.centreX - shape.half + then.u * shape.side, top(surface).toDouble(), shape.centreZ - shape.halfZ + then.v * shape.sideZ)
			if (level.gameTime % WARM_EVERY == 0L) Throats.warm(surface, there, wait = false)
			return
		}
		// (Not a player (its client moves it): through only once where it'll come out's loaded, or it's waited long; it
		// carries on falling meanwhile, and comes out as far under the plane as it went under the shell.)
		if (entity !is ServerPlayer && !surface.chunkSource.hasChunk(Mth.floor(x) shr 4, Mth.floor(z) shr 4)) {
			val since = waiting.getOrPut(entity) { level.gameTime }
			if (level.gameTime - since < MOST_WAIT_TICKS) {
				Throats.warm(surface, Vec3(x, y, z), wait = false)
				return
			}
		}
		waiting.remove(entity)
		val frame = DoubleArray(9).also { chart.frame(spin, it) }
		val toSurface = shellToPlane(frame)
		// (Its motion over the ground under it: the ground's turning with the planet taken off.)
		val spinning = ground(centre, SphereFrames.day(body))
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
		val shape = GlobeMaps.shapeOf(body)
		val u = (centre.x - (shape.centreX - shape.half)) / shape.side
		val v = (centre.z - (shape.centreZ - shape.halfZ)) / shape.sideZ
		val spin = SphereFrames.spin(system, body, SystemBodies.seconds(sphere))
		val chart = GlobeChart().also { it.startAt(u, v) }
		val frame = DoubleArray(9).also { chart.frame(spin, it) }
		val r = SphereFrames.trueRadius(body) + shellHeight(level) + (centre.y - top) + PAST
		val at = Vec3(frame[0] * r, frame[1] * r, frame[2] * r)
		if (centre.y < top) {
			Throats.warm(sphere, at, wait = false)
			return
		}
		val toSphere = shellToPlane(frame).transpose()
		// (Its motion over the ground, and the ground's turning with the planet put back.)
		val spinning = ground(at, SphereFrames.day(body))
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
		tracked.chart.follow(doubleArrayOf(centre.x, centre.y, centre.z), SphereFrames.spin(system, body, SystemBodies.seconds(level)))
		return tracked.chart
	}

	/** Where each player was last tick (their level and place), for their motion. */
	private val lastPlace = WeakHashMap<ServerPlayer, Pair<ResourceKey<Level>, Vec3>>()

	/**
	 * [entity]'s motion along its level's axes, blocks a tick: a player's from where it was last tick (its client moves
	 * it: the server's own velocity and old place for it don't follow).
	 */
	fun motion(entity: Entity): Vec3 {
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
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { charts.clear(); lastPlace.clear(); shellHeights.clear() }
	}
}
