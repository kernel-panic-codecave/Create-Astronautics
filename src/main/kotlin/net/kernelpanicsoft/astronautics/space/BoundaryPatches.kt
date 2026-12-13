package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.portal.SpherePortalShape
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.joml.Quaterniond
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import qouteall.q_misc_util.my_util.DQuaternion
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Ships through boundaries that aren't flat portals: Immersive Portals: Aeronautics straddles and carries ships through
 * flat, unscaled portals only (PlanarShipPortalsMixin). As a ship nears one, a patch is put where its path meets it: a
 * square pair of flat portals, this side's on the boundary (tangent to it, if it's a sphere) and its pair where the
 * boundary's map takes that place, turned as the map turns things there, each unscaled. Three kinds:
 * - **A star system's boundary** (SystemDimensions), a sphere between its cell and its system: the same place either
 *   side, unturned.
 * - **A planet's shell** (SurfaceCrossing.shellHeight over its globe in its sphere of influence): to its surface's top plane,
 *   at the map's place under the ship by its own chart (each ship's carried as a thing's is: SurfaceCrossing), turned so
 *   the shell's east, north and up there are the plane's +x, −z and +y.
 * - **A surface's top plane**, crossed going up: to the shell over the place's own latitude and longitude.
 * Height past the boundary is kept one for one (a patch that has to go a little past it, for a ship that's already
 * there, leads as far past the other side). At a ship's size a sphere is flat to within L² / 8r (a 50 block hull at
 * Earth's shell: 0.2 of a block); a patch's square sags a little under it away from its middle, so a ship crossing
 * at a shallow angle crosses it a little low, which the pair's rigid map carries all the same.
 *
 * A patch stays while a ship is near it or touches it (a patch a ship touches is never moved: it may be straddling
 * it), and is taken away [IDLE_TICKS] after; a ship that's slid off its patch's middle without touching it gets a new
 * one. A planet's patch is put only when its ship's [TURNING_LEAD_TICKS] from crossing, where its path meets the boundary,
 * aimed for when it'll cross there (the planet as it'll be turned then: its ground turns some 800 blocks a second at
 * Earth's shell, 100 : 1), and kept: its far side's had time to load, and isn't asked for afresh each tick.
 *
 * Within a patch the boundary itself carries nothing ([covers]: CellFacePortal, SurfaceCrossing): what's there (a
 * ship's riders, anything loose) goes through the patch, so Aeronautics hands riders over with their ship.
 */
object BoundaryPatches {
	const val TAG = "astronautics:system_boundary_patch"

	/** A patch's half width (blocks), at the least: twice a ship's half diagonal and [EDGE] more, if that's more. */
	private const val LEAST_HALF = 128.0

	/** How far inside a patch's edge a ship's box must stay to keep it. */
	private const val EDGE = 16.0

	/** How near a boundary (blocks, besides its size) a ship's patch is put, and how many ticks of its speed more. */
	private const val LEAD = 64.0
	private const val LOOKAHEAD_TICKS = 10.0

	/** How long an unused patch (no ship near or touching it) stays. */
	private const val IDLE_TICKS = 100

	/** Where a ship's centre was last tick, for its velocity. */
	private val lastCentre = HashMap<UUID, Vec3>()

	/** Each ship's chart of the planet whose sphere of influence it's in (and which that is). */
	private val charts = HashMap<UUID, Pair<ResourceKey<Level>, GlobeChart>>()

	/** Each patch's side (its portal's id) to its pair, and when each pair was last used. */
	private val pairOf = HashMap<UUID, UUID>()
	private val lastUsed = HashMap<UUID, Int>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStartingEvent> {
			lastCentre.clear()
			lastPlayer.clear()
			lastShip.clear()
			kicks.clear()
			charts.clear()
			pairOf.clear()
			lastUsed.clear()
		}
		// (A patch is for a ship there now: none's kept across a restart.)
		NeoForge.EVENT_BUS.addListener<LevelEvent.Load> { event ->
			val level = event.level as? ServerLevel ?: return@addListener
			val storage = GlobalPortalStorage.get(level)
			if (storage.data.any { it.portalTag == TAG }) storage.removePortals { it.portalTag == TAG }
		}
	}

	/** [level]'s patches (its side of each). */
	fun patches(level: Level): List<Portal> = GlobalPortalStorage.getGlobalPortals(level).filter { it.portalTag == TAG }

	/** Whether [pos] in [level] is over a patch: on it, within [depth] blocks of its plane either side. */
	fun covers(level: Level, pos: Vec3, depth: Double = 4.0): Boolean = patches(level).any { within(it, pos, depth, 0.0) }

	/** Whether [pos] is within [depth] of [patch]'s plane and [inset] inside its square. */
	private fun within(patch: Portal, pos: Vec3, depth: Double, inset: Double): Boolean {
		val d = pos.subtract(patch.originPos)
		val half = patch.width / 2.0 - inset
		return abs(d.dot(patch.normal)) <= depth && abs(d.dot(patch.axisW)) <= half && abs(d.dot(patch.axisH)) <= half
	}

	/** Where a boundary's map takes a place on it: into [level], to [at], turned [turn] (this side's axes to that one's). */
	private class Crossing(val level: ServerLevel, val at: Vec3, val turn: Quaterniond)

	/**
	 * One of [level]'s boundaries: how far [centre] is from it (signed: positive on the side it's crossed from), the
	 * place on it a ship at [centre] moving [velocity] (a tick) would cross at, which way its patch faces there, and
	 * where its map takes that place (null if it's nowhere: no surface yet, say).
	 */
	private interface Boundary {
		/** Whether its map moves with time (a turning planet's): its patches then go stale. */
		val turns: Boolean get() = false

		/**
		 * Whether its patches are drawn: where nothing else shows what's across (a planet's shell and plane, for now);
		 * not where a sphere portal does (a star system's boundary), its patches then only what ships straddle.
		 */
		val shown: Boolean get() = true
		fun distance(centre: Vec3): Double
		fun crossingPoint(centre: Vec3, velocity: Vec3, lookahead: Double = LOOKAHEAD_TICKS): Vec3

		/** In how many ticks a ship at [centre] moving [velocity] (a tick) reaches it, if it's heading to. */
		fun ticksToCross(centre: Vec3, velocity: Vec3): Double?
		fun front(at: Vec3): Vec3
		/** Where its map takes [at], as it will [ahead] ticks on, when the ship crosses there (a turning planet's moves). */
		fun map(ship: UUID, at: Vec3, ahead: Double = 0.0): Crossing?
	}

	/** A sphere at [origin] of [radius], crossed going [inward] or out. */
	private abstract class SphereBoundary(val origin: Vec3, val radius: Double, val inward: Boolean) : Boundary {
		override fun distance(centre: Vec3): Double = (centre.distanceTo(origin) - radius) * (if (inward) 1.0 else -1.0)

		/** Where the ship's path meets the sphere, if it does soon; else the place under it. */
		override fun crossingPoint(centre: Vec3, velocity: Vec3, lookahead: Double): Vec3 {
			val c = centre.subtract(origin)
			val v = velocity.scale(lookahead)
			// (|c + v t| = r, for t in 0..1: the path's next meeting with the sphere.)
			val a = v.lengthSqr()
			if (a > 1e-9) {
				val b = 2.0 * c.dot(v)
				val k = c.lengthSqr() - radius * radius
				val disc = b * b - 4.0 * a * k
				if (disc >= 0.0) {
					val root = sqrt(disc)
					val t = listOf((-b - root) / (2.0 * a), (-b + root) / (2.0 * a)).filter { it in 0.0..1.0 }.minOrNull()
					if (t != null) return origin.add(c.add(v.scale(t)))
				}
			}
			val d = c.length()
			return if (d < 1e-6) origin.add(0.0, radius, 0.0) else origin.add(c.scale(radius / d))
		}

		override fun front(at: Vec3): Vec3 = at.subtract(origin).normalize().scale(if (inward) 1.0 else -1.0)

		override fun ticksToCross(centre: Vec3, velocity: Vec3): Double? {
			val c = centre.subtract(origin)
			val a = velocity.lengthSqr()
			if (a < 1e-12) return null
			val b = 2.0 * c.dot(velocity)
			val k = c.lengthSqr() - radius * radius
			val disc = b * b - 4.0 * a * k
			if (disc < 0.0) return null
			val root = sqrt(disc)
			return listOf((-b - root) / (2.0 * a), (-b + root) / (2.0 * a)).filter { it >= 0.0 }.minOrNull()
		}
	}

	/** A plane at height [y] (a surface's top), crossed going up. */
	private abstract class PlaneBoundary(val y: Double) : Boundary {
		override fun distance(centre: Vec3): Double = y - centre.y

		override fun ticksToCross(centre: Vec3, velocity: Vec3): Double? =
			if (velocity.y > 1e-6 && centre.y <= y) (y - centre.y) / velocity.y else null

		override fun crossingPoint(centre: Vec3, velocity: Vec3, lookahead: Double): Vec3 {
			if (velocity.y > 1e-6) {
				val t = (y - centre.y) / velocity.y
				if (t in 0.0..lookahead) return Vec3(centre.x + velocity.x * t, y, centre.z + velocity.z * t)
			}
			return Vec3(centre.x, y, centre.z)
		}

		override fun front(at: Vec3): Vec3 = Vec3(0.0, -1.0, 0.0)
	}

	/** [level]'s boundaries a ship might cross. */
	private fun boundaries(level: ServerLevel): List<Boundary> {
		val out = ArrayList<Boundary>(1)
		if (SpaceDimensions.isSpace(level)) {
			GlobalPortalStorage.get(level).data.firstOrNull { it.portalTag == SystemDimensions.TAG && it.portalShape is SpherePortalShape }?.let { sphere ->
				val other = level.server.getLevel(sphere.destDim) ?: return@let
				// (Crossed from outside in the cell, from inside in the system.)
				val inCell = sphere.portalShape === SpherePortalShape.INWARD
				out += object : SphereBoundary(sphere.originPos, sphere.width / 2.0, inCell) {
					override val shown get() = false
					override fun map(ship: UUID, at: Vec3, ahead: Double) = Crossing(other, at, Quaterniond())
				}
			}
		}
		planetShell(level)?.let { out += it }
		surfaceTop(level)?.let { out += it }
		return out
	}

	/** A sphere of influence's planet's shell, if its planet has a surface: down to that surface's top plane. */
	private fun planetShell(level: ServerLevel): Boundary? {
		val (star, _) = SphereFrames.anchorOf(level.dimension()) ?: return null
		val (system, body) = SphereFrames.body(GalaxyWorld.of(level.server), level.dimension()) ?: return null
		val galaxyBody = body.body ?: return null
		if (!galaxyBody.overworld && !galaxyBody.nether && PlanetSurfaces.plan(level.server, star, galaxyBody) == null) return null
		val shell = SphereFrames.trueRadius(body) + (SurfaceCrossing.shellHeight(level.dimension()) { PlanetSurfaces.surface(level.server, star, galaxyBody) } ?: return null)
		return object : SphereBoundary(Vec3.ZERO, shell, true) {
			override val turns = true
			override fun map(ship: UUID, at: Vec3, ahead: Double): Crossing? {
				val surface = PlanetSurfaces.surface(level.server, star, galaxyBody) ?: return null
				// (The planet as it'll be turned when the ship crosses: so it comes down where it'll be over then.)
				val spin = SphereFrames.spin(system, body, SystemBodies.seconds(level) + ahead / 20.0)
				// (The ship's chart, carried on to where it'll cross.)
				val chart = charts[ship]?.takeIf { it.first == level.dimension() }?.second?.copy() ?: GlobeChart()
				chart.follow(doubleArrayOf(at.x, at.y, at.z), spin)
				val shape = GlobeMaps.shapeOf(body)
				val frame = DoubleArray(9).also { chart.frame(spin, it) }
				val height = at.length() - shell
				val to = Vec3(shape.centreX - shape.half + chart.u * shape.side, SurfaceCrossing.top(surface) + height,
					shape.centreZ - shape.halfZ + chart.v * shape.sideZ)
				return Crossing(surface, to, Quaterniond().setFromNormalized(SurfaceCrossing.shellToPlane(frame)))
			}
		}
	}

	/** A planet's surface's top plane, if [level]'s one: up to the shell over the place's own latitude and longitude. */
	private fun surfaceTop(level: ServerLevel): Boundary? {
		val (star, galaxyBody) = PlanetSurfaces.bodyOf(level.server, level.dimension()) ?: return null
		val top = SurfaceCrossing.top(level).toDouble()
		return object : PlaneBoundary(top) {
			override val turns = true
			override fun map(ship: UUID, at: Vec3, ahead: Double): Crossing? {
				val sphere = SphereFrames.level(level.server, star, galaxyBody.path)
				val (system, body) = SphereFrames.body(GalaxyWorld.of(level.server), sphere.dimension()) ?: return null
				val shape = GlobeMaps.shapeOf(body)
				val chart = GlobeChart().also {
					it.startAt((at.x - (shape.centreX - shape.half)) / shape.side, (at.z - (shape.centreZ - shape.halfZ)) / shape.sideZ)
				}
				val frame = DoubleArray(9).also { chart.frame(SphereFrames.spin(system, body, SystemBodies.seconds(sphere) + ahead / 20.0), it) }
				val r = SphereFrames.trueRadius(body) + SurfaceCrossing.shellHeight(level) + (at.y - top)
				return Crossing(sphere, Vec3(frame[0] * r, frame[1] * r, frame[2] * r),
					Quaterniond().setFromNormalized(SurfaceCrossing.shellToPlane(frame).transpose()))
			}
		}
	}

	/** Where each player was last tick (their level and place): to see who a patch has carried. */
	private val lastPlayer = HashMap<UUID, Pair<ResourceKey<Level>, Vec3>>()

	/**
	 * Players a patch has carried (Aeronautics hands a ship's riders over with it, keeping their own look: it knows
	 * nothing of their frame, PlayerOrientation): each turned by the patch's turn, as our own crossings turn them, so
	 * they come out looking and moving as they were (or their own motion, turned as the sphere had it, may carry them
	 * back through).
	 */
	private fun turnCarried(server: MinecraftServer) {
		val seen = HashSet<UUID>()
		for (player in server.playerList.players) {
			seen += player.uuid
			val here = player.level().dimension() to player.position()
			val before = lastPlayer.put(player.uuid, here) ?: continue
			if (before.first == here.first) continue
			// (A seated rider's camera is its ship's (carried through by its pose): no frame turned for it.)
			if (player.isPassenger) continue
			val from = server.getLevel(before.first) ?: continue
			val patch = patches(from).firstOrNull { it.destDim == here.first && within(it, before.second, CARRIED_DEPTH, -CARRIED_DEPTH) } ?: continue
			val r = patch.rotationD ?: continue
			val turn = Quaterniond(r.x, r.y, r.z, r.w)
			if (turn.w() * turn.w() > 1.0 - 1e-12) continue
			net.kernelpanicsoft.astronautics.CreateAstronautics.LOGGER.info("Patch {} carried {} into {}: frame turned {} (riding {})",
				patch.uuid, player.name.string, here.first.location(), turn, player.vehicle)
			net.kernelpanicsoft.astronautics.entity.PlayerOrientation.turn(player, turn, here.first)
		}
		lastPlayer.keys.retainAll(seen)
	}

	/**
	 * Where each ship was last seen (its level and middle, and when: the server's tick): to see which a patch has
	 * carried (kept a while unseen: in a handover a ship may be in neither level for a tick).
	 */
	private val lastShip = HashMap<UUID, Triple<ResourceKey<Level>, Vec3, Int>>()

	/** How long a ship's last place is kept unseen (ticks). */
	private const val SHIP_MEMORY_TICKS = 200

	/**
	 * Ships a planet's patch has carried, given the ground's motion: Aeronautics carries a ship's velocity through a patch
	 * turned only, but the globe turns and its surface doesn't (SurfaceCrossing.ground): one going up out of a surface
	 * leaves with the ground's motion where it comes out, ω × r; one coming down has it taken off (as the patch turns
	 * it): steered to over its first ticks there ([giveKicks]).
	 */
	private fun spinCarried(server: MinecraftServer, level: ServerLevel, ship: dev.ryanhcode.sable.sublevel.SubLevel, centre: Vec3) {
		val before = lastShip.put(ship.uniqueId, Triple(level.dimension(), centre, server.tickCount)) ?: return
		if (before.first == level.dimension()) return
		val from = server.getLevel(before.first) ?: return
		val patch = patches(from).firstOrNull { it.destDim == level.dimension() && within(it, before.second, CARRIED_DEPTH * 4, -CARRIED_DEPTH * 4) } ?: return
		val galaxy = GalaxyWorld.of(server)
		val goingUp = SphereFrames.anchorOf(level.dimension()) != null
		val sphere = if (goingUp) level else from
		val (system, body) = SphereFrames.body(galaxy, sphere.dimension()) ?: return
		val day = SphereFrames.day(body)
		// (Blocks a tick, the ground's; a ship's velocity's blocks a second.)
		val change = if (goingUp) SurfaceCrossing.ground(centre, day).scale(20.0)
			else patch.transformLocalVecNonScale(SurfaceCrossing.ground(before.second, day)).scale(-20.0)
		// (Steered to over a few ticks: the handover goes on setting the arrived ship's velocity for some ticks after.)
		val along = change.length()
		if (along < 1e-6) return
		val way = change.scale(1.0 / along)
		val handle = dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(ship as dev.ryanhcode.sable.sublevel.ServerSubLevel) ?: return
		val now = handle.getLinearVelocity(org.joml.Vector3d())
		kicks[ship.uniqueId] = Kick(level.dimension(), way, now.x * way.x + now.y * way.y + now.z * way.z + along, server.tickCount + KICK_TICKS)
	}

	/**
	 * A ship in [level] to be moving [target] blocks a second along [way] (its velocity that way as it arrived, and its
	 * change), till [until] (the server's tick).
	 */

	private class Kick(val level: ResourceKey<Level>, val way: Vec3, val target: Double, val until: Int)

	private val kicks = HashMap<UUID, Kick>()

	/** How long after a ship's handed over its velocity's steered to its kick (ticks). */
	private const val KICK_TICKS = 10

	/** Each kicked ship's velocity along its kick's way steered to its target, an impulse its mass times the gap. */
	private fun giveKicks(server: MinecraftServer) {
		val each = kicks.entries.iterator()
		while (each.hasNext()) {
			val (id, kick) = each.next()
			if (server.tickCount > kick.until) { each.remove(); continue }
			val level = server.getLevel(kick.level) ?: continue
			val ship = SubLevelContainer.getContainer(level)?.allSubLevels?.firstOrNull { it.uniqueId == id && !it.isRemoved } ?: continue
			val handle = dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(ship as dev.ryanhcode.sable.sublevel.ServerSubLevel) ?: continue
			val mass = ship.massTracker.takeUnless { it.isInvalid }?.mass ?: continue
			val v = handle.getLinearVelocity(org.joml.Vector3d())
			val gap = kick.target - (v.x * kick.way.x + v.y * kick.way.y + v.z * kick.way.z)
			if (kotlin.math.abs(gap) < 1e-3) continue
			// (An impulse's along the ship's own axes, its velocity along the level's.)
			val impulse = ship.logicalPose().transformNormalInverse(org.joml.Vector3d(kick.way.x, kick.way.y, kick.way.z).mul(gap * mass))
			handle.applyLinearAndAngularImpulse(impulse, org.joml.Vector3d(), true)
		}
	}

	/** How far from a patch (blocks, off its plane and past its edge) a player it carried was the tick before. */
	private const val CARRIED_DEPTH = 24.0

	private fun tick(server: MinecraftServer) {
		turnCarried(server)
		giveKicks(server)
		val now = server.tickCount
		val seen = HashSet<UUID>()
		val touched = HashSet<UUID>()
		// (A copy: making a patch may make its far side's level (a sphere of influence, a surface), adding to the server's.)
		for (level in server.allLevels.toList()) {
			val container = SubLevelContainer.getContainer(level) ?: continue
			val ships = container.allSubLevels.filter { !it.isRemoved }
			if (ships.isEmpty()) continue
			val bounds = boundaries(level)
			val inSphere = SphereFrames.anchorOf(level.dimension()) != null
			val spin = if (inSphere) SphereFrames.body(GalaxyWorld.of(server), level.dimension())?.let { (system, body) ->
				SphereFrames.spin(system, body, SystemBodies.seconds(level)) } else null
			for (ship in ships) {
				seen += ship.uniqueId
				val box = IPSableBridge.worldAabb(ship)
				val centre = box.center
				spinCarried(server, level, ship, centre)
				// (A jump, as through a portal, isn't motion.)
				val velocity = lastCentre.put(ship.uniqueId, centre)?.let { centre.subtract(it) }?.takeIf { it.length() < 1000.0 } ?: Vec3.ZERO
				// (Its chart carried along, started (at the true place under it) as it arrives.)
				if (spin != null) {
					val chart = charts[ship.uniqueId]?.takeIf { it.first == level.dimension() }?.second
						?: GlobeChart().also { charts[ship.uniqueId] = level.dimension() to it }
					chart.follow(doubleArrayOf(centre.x, centre.y, centre.z), spin)
				}
				if (bounds.isEmpty()) continue
				val extent = 0.5 * Vec3(box.xsize, box.ysize, box.zsize).length()
				val reach = box.inflate(1.0)
				val mine = patches(level)
				mine.filter { it.thinBoundingBox.intersects(reach) && within(it, centre, extent + 1.0, -extent) }.forEach { touched += it.uuid }
				for (boundary in bounds) {
					val d = boundary.distance(centre)
					// (A turning planet's: put only when it's about to cross (its map's then as near right as it needs to
					// be, and the far side's had [TURNING_LEAD_TICKS] to load), never put again: one put each tick as
					// the ground turns under it would ask for fresh far chunks each tick.)
					val due = if (boundary.turns) boundary.ticksToCross(centre, velocity)?.takeIf { it <= TURNING_LEAD_TICKS } else null
					if (boundary.turns) {
						if (due == null && d > extent + 2.0) continue
					} else if (d > extent + LEAD + LOOKAHEAD_TICKS * velocity.length()) continue
					if (d < -(extent + LEAD)) continue
					val at = if (boundary.turns) boundary.crossingPoint(centre, velocity, TURNING_LEAD_TICKS) else boundary.crossingPoint(centre, velocity)
					// (Already past it: the patch just ahead of where it is, as far past, so it crosses on its next step.)
					val place = if (d < 0.0) centre.add(velocity.normalize().scale(1.0)).let { ahead ->
						if (velocity.lengthSqr() < 1e-12) centre else ahead } else at
					val keep = mine.firstOrNull { within(it, place, SAG, extent + EDGE) } ?: mine.firstOrNull { it.uuid in touched }
						?: if (boundary.turns) mine.firstOrNull { within(it, centre, SAG + TURNING_LEAD_TICKS * velocity.length(), extent + EDGE) } else null
					if (keep != null) {
						touched += keep.uuid
						continue
					}
					val crossing = boundary.map(ship.uniqueId, place, due ?: 0.0) ?: continue
					add(level, place, boundary.front(at), max(LEAST_HALF, 2.0 * extent + EDGE), crossing, boundary.shown)
				}
			}
		}
		lastCentre.keys.retainAll(seen)
		lastShip.values.removeIf { server.tickCount - it.third > SHIP_MEMORY_TICKS }
		charts.keys.retainAll(seen)
		for (id in touched) pairOf[id]?.let { lastUsed[it] = now }
		// (Unused pairs away, both sides together.)
		val idle = lastUsed.filterValues { now - it > IDLE_TICKS }.keys
		if (idle.isEmpty()) return
		val sides = pairOf.filterValues { it in idle }.keys
		for (level in server.allLevels.toList()) {
			if (patches(level).any { it.uuid in sides }) GlobalPortalStorage.get(level).removePortals { it.uuid in sides }
		}
		pairOf.keys.removeAll(sides)
		lastUsed.keys.removeAll(idle)
	}

	/** How long before a ship reaches a turning planet's boundary (ticks) its patch is put. */
	private const val TURNING_LEAD_TICKS = 60.0

	/** How far off a patch's plane a point on the sphere under it can be (blocks): the sphere's sag over the patch, and more. */
	private const val SAG = 16.0

	/**
	 * A patch of half width [half] at [at] in [level], crossed from the side [front] points to, and its pair where
	 * [crossing] takes it: there, its axes turned by the crossing's turn, facing back (crossed from the side the ship
	 * comes out on), leading back by the turn's inverse; both drawn if [shown].
	 */
	private fun add(level: ServerLevel, at: Vec3, front: Vec3, half: Double, crossing: Crossing, shown: Boolean) {
		val up = if (abs(front.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
		val h = up.subtract(front.scale(front.dot(up))).normalize()
		// (A portal's front is axisW × axisH: w × h = front.)
		val w = h.cross(front)
		val turn = crossing.turn
		fun turned(v: Vec3) = org.joml.Vector3d(v.x, v.y, v.z).let { turn.transform(it); Vec3(it.x, it.y, it.z) }
		val here = patch(level, at, w, h, 2.0 * half, crossing.level.dimension(), crossing.at, turn, shown)
		val there = patch(crossing.level, crossing.at, turned(w.scale(-1.0)), turned(h), 2.0 * half, level.dimension(), at,
			Quaterniond(turn).conjugate(), shown)
		GlobalPortalStorage.get(level).addPortal(here)
		GlobalPortalStorage.get(crossing.level).addPortal(there)
		// (Where the ship will come out, loaded before it gets there.)
		net.kernelpanicsoft.astronautics.throat.Throats.warm(crossing.level, crossing.at, wait = false)
		val pair = UUID.randomUUID()
		pairOf[here.uuid] = pair
		pairOf[there.uuid] = pair
		lastUsed[pair] = level.server.tickCount
	}

	private fun patch(level: ServerLevel, at: Vec3, w: Vec3, h: Vec3, size: Double, to: ResourceKey<Level>, dest: Vec3, turn: Quaterniond, shown: Boolean): Portal {
		val portal = AstronauticsEntities.CELL_FACE_PORTAL.get().create(level)!!
		portal.originPos = at
		portal.setOrientationAndSize(w, h, size, size)
		portal.setDestinationDimension(to)
		portal.setDestination(dest)
		if (!(turn.w() * turn.w() > 1.0 - 1e-12)) portal.setRotationTransformation(DQuaternion.fromMcQuaternion(turn))
		portal.portalTag = TAG
		portal.isInteractable = false
		// (Not drawn where a sphere portal shows what's across: only a ship's straddle uses it there.)
		portal.setIsVisible(shown)
		return portal
	}
}
