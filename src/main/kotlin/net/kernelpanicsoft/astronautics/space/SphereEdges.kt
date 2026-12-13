package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.portal.SpherePortalShape
import net.kernelpanicsoft.astronautics.throat.Throats
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Vector3d
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import java.util.UUID

/**
 * A sphere of influence's edge (docs/space.md: grids; the view across): a pair of scaled sphere portals
 * ([SphereEdgePortal]), one round the body in the dimension it's in (its system's, or its planet's sphere for a moon's)
 * crossed going in, one round the sphere's origin crossed going out, scaled by the grids' ratio (Grid.ratio: 1, where
 * they're made).
 * Each follows its body along its rails, each tick, on the server and on each client alike (where it is needs nothing
 * sent: either side has the galaxy).
 *
 * Crossed through the portals: a player by its client, a loose thing by Immersive Portals on the server, each its place
 * and velocity scaled and its body's velocity taken off or put back (SphereEdgePortal); a ship in one step
 * ([crossShips]: Aeronautics' straddling takes unscaled portals only), by Aeronautics' own move (its riders, glue and
 * contraptions with it), its velocity carried the same way.
 *
 * Made as anything nears a sphere ([APPROACH] of its reach), and kept. Not drawn yet ([VIEW]): a scaled portal's view
 * builds a new area of chunk sections each frame as the camera moves (SystemDimensions); the globes show what's across.
 */
object SphereEdges {
	const val TAG = "astronautics:sphere_edge"

	/** How near a sphere (in its reaches, from its body) anything comes before its edge is made: from outside, inside. */
	private const val APPROACH = 1.5
	private const val APPROACH_INSIDE = 0.5

	/** How far past the other side a ship arrives, besides its own half size (blocks). */
	private const val PAST = 2.0

	/** How far along its path past the far side a ship's chunks are loaded as it crosses: seconds of it, blocks at most. */
	private const val AHEAD_SECONDS = 5.0
	private const val MOST_AHEAD = 512.0

	/** How often (ticks) what's near each edge is looked for. */
	private const val LOOK_EVERY = 10

	/** Whether the edges are drawn (`-Dastronautics.sphereEdgeView=true`): not yet by default. */
	private val VIEW = java.lang.Boolean.getBoolean("astronautics.sphereEdgeView")

	/** Where each ship's centre was last tick, and in which dimension. */
	private val lastCentre = HashMap<UUID, Pair<ResourceKey<Level>, Vec3>>()

	/** How many ships have crossed an edge (since the game started): for tests to wait on. */
	@Volatile
	var crossings = 0
		private set

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStartingEvent> { lastCentre.clear() }
	}

	/** Whether [portal] is an edge's side crossed going in (round the body, in the dimension it's in). */
	fun goesIn(portal: Portal): Boolean = portal.portalShape === SpherePortalShape.INWARD

	/** The sphere [portal]'s an edge of. */
	private fun sphereOf(portal: Portal): ResourceKey<Level> = if (goesIn(portal)) portal.destDim else portal.level().dimension()

	private fun galaxyOf(level: Level): Galaxy? = (level as? ServerLevel)?.let { GalaxyWorld.of(it.server) } ?: GalaxyWorld.client

	private fun framesOf(level: Level): (ResourceKey<Level>) -> LocalFrames.Frame? {
		val server = (level as? ServerLevel)?.server
		return if (server != null) { key -> LocalFrames.frame(server, key) } else LocalFrames::clientFrame
	}

	/** [portal]'s body's velocity in the dimension it's in (blocks a second, that dimension's grid), now. */
	fun frameVelocity(portal: Portal): Vec3? {
		val level = portal.level()
		val v = DoubleArray(3)
		SphereFrames.origin(galaxyOf(level) ?: return null, framesOf(level), sphereOf(portal), SystemBodies.seconds(level), null, v) ?: return null
		return Vec3(v[0], v[1], v[2])
	}

	/** [level]'s edges (its side of each). */
	fun edges(level: Level): List<Portal> = GlobalPortalStorage.getGlobalPortals(level).filter { it.portalTag == TAG }

	/** Puts [level]'s edges where their bodies are now (each side, server and client alike). */
	fun follow(level: Level) {
		val edges = edges(level)
		if (edges.isEmpty()) return
		val galaxy = galaxyOf(level) ?: return
		val frames = framesOf(level)
		val t = SystemBodies.seconds(level)
		val r = DoubleArray(3)
		for (edge in edges) {
			SphereFrames.origin(galaxy, frames, sphereOf(edge), t, r, null) ?: continue
			val at = Vec3(r[0], r[1], r[2])
			if (goesIn(edge)) {
				edge.originPos = at
				edge.updateCache()
			} else edge.setDestination(at)
		}
	}

	private fun tick(server: MinecraftServer) {
		for (level in server.allLevels) follow(level)
		if (server.tickCount % LOOK_EVERY == 0) for (level in server.allLevels) approach(level)
		crossShips(server)
	}

	/**
	 * The bodies whose outermost places (their maps, or their spheres: SphereFrames.outermost) are in [key] (a system's
	 * planets; a planet's sphere's moons, those its map has outside it), and its system.
	 */
	fun inside(galaxy: Galaxy, key: ResourceKey<Level>): Pair<PlaySystem, List<PlayBody>>? {
		SystemDimensions.starOf(key)?.let { star ->
			val system = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
			return system to system.bodies.filter { it.star < 0 && SphereFrames.parentOf(system, it) == null }
		}
		val (system, body) = SphereFrames.body(galaxy, key) ?: return null
		// (A sphere with a map holds the moons wholly inside it; its map the rest.)
		val moons = system.bodies.filter { it.star < 0 && it.parent === body }
		if (!SphereFrames.hasMap(body)) return system to moons
		val sphere = SphereFrames.anchorOf(key) != null
		return system to moons.filter { SphereFrames.inPlanetsSphere(system, it) == sphere }
	}

	/**
	 * Makes the edges of the spheres in [level] that a player or a ship is near (from outside), and, if [level]'s a
	 * sphere, its own if one's nearing its edge from inside.
	 */
	private fun approach(level: ServerLevel) {
		val ships = SubLevelContainer.getContainer(level)?.allSubLevels.orEmpty()
		if (level.players().isEmpty() && ships.isEmpty()) return
		val places = level.players().map { it.position() } + ships.map { it.logicalPose().position().let { p -> Vec3(p.x(), p.y(), p.z()) } }
		val galaxy = GalaxyWorld.of(level.server)
		// (Its own: past [APPROACH_INSIDE] of its reach from its body.)
		SphereFrames.body(galaxy, level.dimension())?.let { (system, body) ->
			val reach = SphereFrames.sphereReach(system, body)
			if (places.any { it.length() > APPROACH_INSIDE * reach }) {
				// (Its planet's sphere, made if it isn't yet: an edge's only between two true-size spheres. A planet's own's
				// crossed through a frame into its system's map: FrameCrossing.)
				val star = SphereFrames.anchorOf(level.dimension())!!.first
				val parent = SphereFrames.parentOf(system, body) ?: return@let
				// (Only if it's in its planet's sphere: else it's in its planet's map, and crossed by frames.)
				if (SphereFrames.containerOf(star, system, body) != SphereFrames.key(star, parent.path)) return@let
				make(SphereFrames.level(level.server, star, parent.path), system, body)
			}
		}
		val (system, bodies) = inside(galaxy, level.dimension()) ?: return
		// (This dimension's grid against its system's: a sphere's scale, 1 for the system's own.)
		val here = Grid.scale(galaxy, level.dimension())
		val star = SphereFrames.anchorOf(level.dimension())?.first ?: SystemDimensions.starOf(level.dimension())!!
		val t = SystemBodies.seconds(level)
		val r = DoubleArray(3)
		for (body in bodies) {
			SphereFrames.origin(galaxy, { null }, SphereFrames.key(star, body.path), t, r, null) ?: continue
			val centre = Vec3(r[0], r[1], r[2])
			if (places.any { it.distanceTo(centre) < APPROACH * SphereFrames.reachTrue(body) / here }) make(level, system, body)
		}
	}

	/**
	 * [body]'s sphere's edge, between [outer] (the dimension it's in) and its own, made if it isn't yet: only where both
	 * grids are 1 (a moon's sphere in a rocky planet's); where the one outside's coarser, what crosses goes through a
	 * frame (FrameCrossing), and an edge made there by an older build's taken away.
	 */
	private fun make(outer: ServerLevel, system: PlaySystem, body: PlayBody) {
		val galaxy = GalaxyWorld.of(outer.server)
		val star = SphereFrames.anchorOf(outer.dimension())?.first ?: SystemDimensions.starOf(outer.dimension()) ?: return
		val key = SphereFrames.key(star, body.path)
		val storage = GlobalPortalStorage.get(outer)
		if (Grid.ratio(galaxy, key, outer.dimension()) != 1.0) {
			if (storage.data.any { it.portalTag == TAG && it.destDim == key }) {
				storage.removePortals { it.portalTag == TAG && it.destDim == key }
				outer.server.getLevel(key)?.let { GlobalPortalStorage.get(it).removePortals { p -> p.portalTag == TAG } }
			}
			return
		}
		if (storage.data.any { it.portalTag == TAG && it.destDim == key }) return
		val r = DoubleArray(3)
		SphereFrames.origin(galaxy, { null }, key, SystemBodies.seconds(outer), r, null) ?: return
		val centre = Vec3(r[0], r[1], r[2])
		val reach = SphereFrames.reachTrue(body) / Grid.scale(galaxy, outer.dimension())
		val sphere = SphereFrames.level(outer.server, star, body.path)
		val ratio = Grid.ratio(galaxy, key, outer.dimension())
		GlobalPortalStorage.get(sphere).removePortals { it.portalTag == TAG && it.destDim == outer.dimension() }
		storage.addPortal(edge(outer, centre, reach, key, Vec3.ZERO, ratio, SpherePortalShape.INWARD))
		GlobalPortalStorage.get(sphere).addPortal(edge(sphere, Vec3.ZERO, reach * ratio, outer.dimension(), centre, 1.0 / ratio, SpherePortalShape.OUTWARD))
		CreateAstronautics.LOGGER.info("Sphere edge: {}'s, in {} (reach {} there, {} inside; {} : 1)", body.name, outer.dimension().location(), reach, reach * ratio, ratio)
	}

	private fun edge(level: ServerLevel, at: Vec3, radius: Double, to: ResourceKey<Level>, dest: Vec3, scale: Double, shape: SpherePortalShape): Portal {
		val portal = AstronauticsEntities.SPHERE_EDGE_PORTAL.get().create(level)!!
		portal.originPos = at
		portal.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), 2.0 * radius, 2.0 * radius)
		portal.portalShape = shape
		portal.setDestinationDimension(to)
		portal.setDestination(dest)
		portal.setScaling(scale)
		portal.portalTag = TAG
		portal.isInteractable = false
		portal.setIsVisible(VIEW)
		return portal
	}

	/** Each ship that's crossed an edge since last tick, moved through it. */
	private fun crossShips(server: MinecraftServer) {
		val seen = HashSet<UUID>()
		for (level in server.allLevels) {
			val edges = edges(level)
			val ships = SubLevelContainer.getContainer(level)?.allSubLevels ?: continue
			for (ship in ships.toList()) {
				if (ship.isRemoved) continue
				seen += ship.uniqueId
				val p = ship.logicalPose().position()
				val centre = Vec3(p.x(), p.y(), p.z())
				val last = lastCentre.put(ship.uniqueId, level.dimension() to centre)?.takeIf { it.first == level.dimension() }?.second ?: continue
				val edge = edges.firstOrNull { crossed(it, last, centre) } ?: continue
				move(level, ship, edge, centre)
			}
		}
		lastCentre.keys.retainAll(seen)
	}

	/** Whether [last] → [now] crossed [edge] the way it's crossed. */
	private fun crossed(edge: Portal, last: Vec3, now: Vec3): Boolean {
		val r = edge.width / 2.0
		val was = last.distanceTo(edge.originPos) - r
		val is_ = now.distanceTo(edge.originPos) - r
		return if (goesIn(edge)) was > 0.0 && is_ <= 0.0 else was < 0.0 && is_ >= 0.0
	}

	private fun move(level: ServerLevel, ship: ServerSubLevel, edge: Portal, centre: Vec3) {
		val there = level.server.getLevel(edge.destDim) ?: return
		val body = RigidBodyHandle.of(ship) ?: return
		val frame = frameVelocity(edge) ?: return
		val s = edge.scale
		val linear = body.getLinearVelocity(Vector3d())
		val angular = body.getAngularVelocity(Vector3d())
		val v = Vec3(linear.x, linear.y, linear.z)
		val moving = if (goesIn(edge)) v.subtract(frame).scale(s) else v.scale(s).add(frame)
		// (Past the far side by its half size: inward going in, outward from the body going out.)
		val box = IPSableBridge.worldAabb(ship)
		val past = 0.5 * maxOf(box.xsize, box.ysize, box.zsize) + PAST
		val offset = centre.subtract(edge.originPos)
		val out = offset.normalize()
		val at = edge.transformPoint(centre).add(if (goesIn(edge)) out.scale(-past) else out.scale(past))
		// (Where it comes out, loaded, and its path on from there for a while: a ship moving into chunks nobody's loaded is
		// put away by Sable.)
		Throats.warm(there, at)
		val speed = moving.length()
		if (speed > 1e-6) {
			val ahead = minOf(speed * AHEAD_SECONDS, MOST_AHEAD)
			var d = 16.0
			// (Its first second's waited for (space's chunks are void: quick to make), so it never comes into one not there
			// yet; the rest loads meanwhile.)
			while (d <= ahead) { Throats.warm(there, at.add(moving.scale(d / speed)), wait = d <= speed); d += 16.0 }
		}
		val moved = IPSableBridge.moveThroughPortal(ship, level, there, at, null,
			IPSableBridge.Velocity(Vector3d(moving.x, moving.y, moving.z), angular))
		if (moved == null) {
			CreateAstronautics.LOGGER.warn("Sphere edge: ship {} couldn't be moved to {}", ship.uniqueId, there.dimension().location())
			return
		}
		lastCentre.remove(ship.uniqueId)
		crossings++
		CreateAstronautics.LOGGER.info("Sphere edge: ship {} {} {} at {} moving {} (was {} at {} moving {})", ship.uniqueId,
			if (goesIn(edge)) "into" else "out to", there.dimension().location(), at, moving, level.dimension().location(), centre, v)
	}
}
