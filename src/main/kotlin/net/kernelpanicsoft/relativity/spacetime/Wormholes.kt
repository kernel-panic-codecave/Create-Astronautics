package net.kernelpanicsoft.relativity.spacetime

import net.kernelpanicsoft.relativity.portal.SpherePortalShape
import net.kernelpanicsoft.relativity.portal.WormholeCrossing
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc
import qouteall.imm_ptl.core.api.PortalAPI
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent
import java.util.UUID
import java.util.WeakHashMap
import net.kernelpanicsoft.relativity.entity.RelativityEntities
import net.kernelpanicsoft.relativity.portal.WormholePortal

/**
 * Morris–Thorne wormholes (WormholeMouth): two mouths, in one level or two, each a field source (its pull and
 * redshift, its throat's shape: the physics' own), and what reaches one's throat heading in comes out of the other's
 * opposite side going on the same way (players carried by the mouths' portals, anything else by [pass]; both to
 * WormholeCrossing.exit).
 * Natural and artificial wormholes alike (they differ in how they're made). Clocks either side stay together (world time:
 * no time difference builds between the mouths). Placed by command (`relativity wormhole`).
 *
 * A wormhole is its two mouths' portals (WormholePortal: they carry its throat, and save and sync with the world); here,
 * on either side, those loaded in each level ([index], kept by their joining and leaving).
 */
object Wormholes {
	/**
	 * A wormhole: its mouths [a] (in [levelA]) and [b] (in [levelB]), its throat (blocks), redshift (blocks: each
	 * mouth's pull) and tunnel's [length] (blocks). A level left null is the one it's added in ([add]).
	 */
	data class Wormhole(
		val a: Vector3dc, val b: Vector3dc, val throat: Double, val redshift: Double,
		val levelA: ResourceKey<Level>? = null, val levelB: ResourceKey<Level>? = null,
		val length: Double = DEFAULT_LENGTH * throat,
	)

	/** A tunnel's length unless given, in throats. */
	const val DEFAULT_LENGTH = 8.0

	/** Each level's loaded mouths, on either side. */
	private val index = WeakHashMap<Level, MutableSet<WormholePortal>>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<EntityJoinLevelEvent> { event ->
			val portal = event.entity as? WormholePortal ?: return@addListener
			synchronized(index) { index.getOrPut(event.level) { HashSet() } += portal }
		}
		NeoForge.EVENT_BUS.addListener<EntityLeaveLevelEvent> { event ->
			val portal = event.entity as? WormholePortal ?: return@addListener
			synchronized(index) { index[event.level]?.remove(portal) }
		}
		SpacetimeField.addProvider { level -> mouths(level).map { it.mouth().source() } }
	}

	/** [level]'s loaded wormhole mouths. */
	fun mouths(level: Level): List<WormholePortal> = synchronized(index) { index[level]?.filter { !it.isRemoved }.orEmpty() }

	/** Adds [wormhole] (its unset levels [level]'s): its mouths' portals, on the server. */
	fun add(level: Level, wormhole: Wormhole) {
		val server = (level as? ServerLevel)?.server ?: return
		val levelA = wormhole.levelA ?: level.dimension()
		val levelB = wormhole.levelB ?: level.dimension()
		val id = UUID.randomUUID()
		fun portal(at: Vector3dc, here: ResourceKey<Level>, to: Vector3dc, there: ResourceKey<Level>) {
			val world = server.getLevel(here) ?: return
			val portal = RelativityEntities.WORMHOLE_PORTAL.get().create(world) ?: return
			portal.wormhole = id
			portal.throat = wormhole.throat
			portal.tunnel = wormhole.length
			portal.redshift = wormhole.redshift
			portal.originPos = Vec3(at.x(), at.y(), at.z())
			portal.setOrientationAndSize(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), 2.0 * wormhole.throat, 2.0 * wormhole.throat)
			portal.setDestinationDimension(there)
			portal.setDestination(Vec3(to.x(), to.y(), to.z()))
			PortalAPI.spawnServerEntity(portal)
		}
		portal(wormhole.a, levelA, wormhole.b, levelB)
		portal(wormhole.b, levelB, wormhole.a, levelA)
	}

	/** The wormholes with a loaded mouth in [level] (each once, from here). */
	fun list(level: Level): List<Wormhole> = mouths(level).distinctBy { it.wormhole }.map { mouth ->
		Wormhole(
			Vector3d(mouth.originPos.x, mouth.originPos.y, mouth.originPos.z), Vector3d(mouth.destPos.x, mouth.destPos.y, mouth.destPos.z),
			mouth.throat, mouth.redshift, level.dimension(), mouth.dimensionTo, mouth.tunnel,
		)
	}

	/** Removes the wormholes with a loaded mouth in [level] (their twins too, wherever they are); how many. */
	fun clear(level: Level): Int {
		val gone = mouths(level).map { it.wormhole }.toSet()
		if (gone.isEmpty()) return 0
		val levels = (level as? ServerLevel)?.server?.allLevels?.toList() ?: listOf(level)
		for (each in levels) for (mouth in mouths(each)) if (mouth.wormhole in gone) mouth.discard()
		return gone.size
	}

	/**
	 * Whether the straight path [from] → [to] (the entity's centre this tick) went in through a mouth (its passing radius,
	 * heading in); if so, [entity] is moved through to its exit (WormholePortal.exit: out of the twin's opposite side),
	 * going on the same way. True if it went through. Not players: the mouths' portals carry them (seamlessly, the
	 * client moving them).
	 */
	fun pass(level: Level, entity: Entity, from: Vector3dc, to: Vector3dc, halfHeight: Double): Boolean {
		if (entity is Player) return false
		for (mouth in mouths(level).map { it.mouth() }) {
			val radius = SpherePortalShape.passRadius(2.0 * mouth.throat)
			val seg = Vector3d(to).sub(from)
			val rel = Vector3d(mouth.center).sub(from)
			val len2 = seg.lengthSquared()
			val t = if (len2 > 0.0) (rel.dot(seg) / len2).coerceIn(0.0, 1.0) else 1.0
			val closest = Vector3d(from).fma(t, seg)
			if (closest.distance(mouth.center) >= radius) continue
			// (Heading in only: on its way out it's been through already.)
			val n = Vector3d(closest).sub(mouth.center)
			val velocity = entity.deltaMovement
			if (n.lengthSquared() > 1e-12 && Vector3d(velocity.x, velocity.y, velocity.z).dot(n) >= 0.0 && seg.dot(n) >= 0.0) continue
			// (Where it is, if it's inside; else, through in one tick, where its path came closest.)
			val inside = if (to.distance(mouth.center) < radius) Vector3d(to) else closest
			val here = Vec3(mouth.center.x(), mouth.center.y(), mouth.center.z())
			val centre = Vec3(inside.x, inside.y, inside.z)
			val out = WormholeCrossing.exit(here, Vec3(mouth.twin.x(), mouth.twin.y(), mouth.twin.z()), mouth.throat, centre)
			val v = WormholeCrossing.exitVelocity(here, mouth.throat, centre, velocity)
			val x = out.x
			val y = out.y - halfHeight
			val z = out.z
			// (Into another level: there, by Immersive Portals' crossing: the client already holds the level it goes into.)
			if (mouth.twinLevel != null) {
				val twinLevel = (level as? ServerLevel)?.server?.getLevel(mouth.twinLevel) ?: return false
				val moved = PortalAPI.teleportEntity(entity, twinLevel, Vec3(x, y, z))
				moved.deltaMovement = v
				moved.hurtMarked = true
				return true
			}
			entity.teleportTo(x, y, z)
			entity.deltaMovement = v
			entity.hurtMarked = true
			// (No interpolation across the gap: it came out there, it didn't travel between.)
			entity.xo = x
			entity.yo = y
			entity.zo = z
			return true
		}
		return false
	}
}
