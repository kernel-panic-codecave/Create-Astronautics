package net.kernelpanicsoft.astronautics.space

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import net.kernelpanicsoft.astronautics.entity.AstronauticsEntities
import net.kernelpanicsoft.astronautics.portal.SpherePortalShape
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import qouteall.imm_ptl.core.portal.Portal
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

/**
 * Ships through a star system's boundary (SystemDimensions): Immersive Portals: Aeronautics straddles and carries ships
 * through flat portals only (PlanarShipPortalsMixin), and the boundary's a sphere. As a ship nears it, a patch is put
 * under it: a square pair of flat portals tangent to the sphere there, the cell's facing out (crossed going in) and
 * the system's its reverse (crossed going out), each unscaled and leading to the same place, as the sphere does. At a
 * ship's size the sphere is flat to within L² / 8r (a 50 block hull at the smallest boundary, 10 000 blocks: 0.03 of a
 * block), so the ship straddles and crosses the patch as any flat portal, and comes out where the sphere would put it.
 *
 * A patch stays while a ship is near it or touches it (a patch a ship touches is never moved: it may be straddling
 * it), and is taken away [IDLE_TICKS] after; a ship that's slid off its patch's middle without touching it gets a new
 * one. Within a patch the sphere carries nothing ([covers], CellFacePortal): what's there (a ship's riders, anything
 * loose) goes through the patch, so Aeronautics hands riders over with their ship.
 */
object BoundaryPatches {
	const val TAG = "create_astronautics:system_boundary_patch"

	/** A patch's half width (blocks), at the least: twice a ship's half diagonal and [EDGE] more, if that's more. */
	private const val LEAST_HALF = 128.0

	/** How far inside a patch's edge a ship's box must stay to keep it. */
	private const val EDGE = 16.0

	/** How near the boundary (blocks, besides its size) a ship's patch is put, and how many ticks of its speed more. */
	private const val LEAD = 64.0
	private const val LOOKAHEAD_TICKS = 10.0

	/** How long an unused patch (no ship near or touching it) stays. */
	private const val IDLE_TICKS = 100

	/** Where a ship's centre was last tick, for its speed. */
	private val lastCentre = HashMap<UUID, Vec3>()

	/** Each patch's side (its portal's id) to its pair, and when each pair was last used. */
	private val pairOf = HashMap<UUID, UUID>()
	private val lastUsed = HashMap<UUID, Int>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerTickEvent.Post> { tick(it.server) }
		NeoForge.EVENT_BUS.addListener<ServerStartingEvent> {
			lastCentre.clear()
			pairOf.clear()
			lastUsed.clear()
		}
		// (A patch is for a ship there now: none's kept across a restart.)
		NeoForge.EVENT_BUS.addListener<LevelEvent.Load> { event ->
			val level = event.level as? ServerLevel ?: return@addListener
			if (!SpaceDimensions.isSpace(level)) return@addListener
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

	private fun tick(server: MinecraftServer) {
		val now = server.tickCount
		val seen = HashSet<UUID>()
		val touched = HashSet<UUID>()
		for (level in server.allLevels) {
			if (!SpaceDimensions.isSpace(level)) continue
			val sphere = GlobalPortalStorage.get(level).data.firstOrNull { it.portalTag == SystemDimensions.TAG && it.portalShape is SpherePortalShape } ?: continue
			val container = SubLevelContainer.getContainer(level) ?: continue
			val r = sphere.width / 2.0
			for (ship in container.allSubLevels) {
				if (ship.isRemoved) continue
				seen += ship.uniqueId
				val box = IPSableBridge.worldAabb(ship)
				val centre = box.center
				// (A jump, as through a portal, isn't speed.)
				val speed = lastCentre.put(ship.uniqueId, centre)?.distanceTo(centre)?.takeIf { it < 1000.0 } ?: 0.0
				val extent = 0.5 * Vec3(box.xsize, box.ysize, box.zsize).length()
				val out = centre.subtract(sphere.originPos)
				val d = out.length()
				if (d < 1e-6) continue
				val reach = box.inflate(1.0)
				val mine = patches(level)
				mine.filter { it.thinBoundingBox.intersects(reach) && within(it, centre, extent + 1.0, -extent) }.forEach { touched += it.uuid }
				if (abs(d - r) > extent + LEAD + LOOKAHEAD_TICKS * speed) continue
				val under = sphere.originPos.add(out.scale(r / d))
				val keep = mine.firstOrNull { within(it, under, SAG, extent + EDGE) } ?: mine.firstOrNull { it.uuid in touched }
				if (keep != null) {
					touched += keep.uuid
					continue
				}
				add(level, sphere, under, out.scale(1.0 / d), max(LEAST_HALF, 2.0 * extent + EDGE))
			}
		}
		lastCentre.keys.retainAll(seen)
		for (id in touched) pairOf[id]?.let { lastUsed[it] = now }
		// (Unused pairs away, both sides together.)
		val idle = lastUsed.filterValues { now - it > IDLE_TICKS }.keys
		if (idle.isEmpty()) return
		val sides = pairOf.filterValues { it in idle }.keys
		for (level in server.allLevels) {
			if (!SpaceDimensions.isSpace(level)) continue
			if (patches(level).any { it.uuid in sides }) GlobalPortalStorage.get(level).removePortals { it.uuid in sides }
		}
		pairOf.keys.removeAll(sides)
		lastUsed.keys.removeAll(idle)
	}

	/** How far off a patch's plane a point on the sphere under it can be (blocks): the sphere's sag over the patch, and more. */
	private const val SAG = 16.0

	/** A patch of half width [half] at [at] on [sphere] (in [level]), [normal] the way out from its centre: both sides. */
	private fun add(level: ServerLevel, sphere: Portal, at: Vec3, normal: Vec3, half: Double) {
		val other = level.server.getLevel(sphere.destDim) ?: return
		val up = if (abs(normal.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
		val h = up.subtract(normal.scale(normal.dot(up))).normalize()
		// (A portal's front is axisW × axisH: crossed from it. In the cell, from outside (w × h = out); in the system,
		// from inside: w turned round.)
		val w = h.cross(normal)
		val inCell = sphere.portalShape === SpherePortalShape.INWARD
		val here = patch(level, at, if (inCell) w else w.scale(-1.0), h, 2.0 * half, other.dimension())
		val there = patch(other, at, if (inCell) w.scale(-1.0) else w, h, 2.0 * half, level.dimension())
		GlobalPortalStorage.get(level).addPortal(here)
		GlobalPortalStorage.get(other).addPortal(there)
		val pair = UUID.randomUUID()
		pairOf[here.uuid] = pair
		pairOf[there.uuid] = pair
		lastUsed[pair] = level.server.tickCount
	}

	private fun patch(level: ServerLevel, at: Vec3, w: Vec3, h: Vec3, size: Double, to: ResourceKey<Level>): Portal {
		val portal = AstronauticsEntities.CELL_FACE_PORTAL.get().create(level)!!
		portal.originPos = at
		portal.setOrientationAndSize(w, h, size, size)
		portal.setDestinationDimension(to)
		portal.setDestination(at)
		portal.portalTag = TAG
		portal.isInteractable = false
		return portal
	}
}
